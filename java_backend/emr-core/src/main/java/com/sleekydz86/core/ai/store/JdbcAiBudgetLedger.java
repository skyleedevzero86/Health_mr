package com.sleekydz86.core.ai.store;

import com.sleekydz86.core.ai.AiBlockReason;
import com.sleekydz86.core.ai.AiBudgetLedger;
import com.sleekydz86.core.ai.AiMetrics;
import com.sleekydz86.core.ai.AiProperties;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiSource;
import com.sleekydz86.core.ai.AiTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
public class JdbcAiBudgetLedger implements AiBudgetLedger {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final AiProperties properties;
    private final Clock clock;
    private final AtomicReference<Double> dayRatio = new AtomicReference<>(0.0);
    private final AtomicReference<Double> monthRatio = new AtomicReference<>(0.0);
    private final Set<String> warnedPeriods = ConcurrentHashMap.newKeySet();

    public JdbcAiBudgetLedger(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate,
            AiProperties properties, Clock clock, AiMetrics metrics) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
        metrics.budgetGauge("day", dayRatio::get);
        metrics.budgetGauge("month", monthRatio::get);
    }

    public String dayKey() {
        return LocalDate.now(clock.withZone(zone())).toString();
    }

    public String monthKey() {
        return LocalDate.now(clock.withZone(zone())).format(MONTH);
    }

    @Override
    public Reservation reserve(String requestId, AiTask task, AiSource source, AiProvider provider,
            BigDecimal estimatedWon) {
        String day = dayKey();
        String month = monthKey();
        AiProperties.Budget budget = properties.getBudget();
        Long callId;
        try {
            callId = transactionTemplate.execute(status -> {
                ensurePeriod(month, "MONTH");
                ensurePeriod(day, "DAY");
                if (!reservePeriod(month, estimatedWon, budget.getMonthlyLimitWon())
                        || !reservePeriod(day, estimatedWon, budget.getDailyLimitWon())) {
                    status.setRollbackOnly();
                    return null;
                }
                return insertReserved(requestId, task, source, provider, day, month, estimatedWon);
            });
        } catch (RuntimeException e) {
            log.error("AI 비용 예약에 실패해 호출을 막습니다 requestId={} 예외={} 조치=DB 연결과 ai_budget_usage 표 확인",
                    requestId, e.getClass().getName());
            recordBlocked(requestId, task, source, provider, AiBlockReason.BUDGET_UNAVAILABLE);
            return Reservation.blocked(AiBlockReason.BUDGET_UNAVAILABLE);
        }
        if (callId == null) {
            log.warn("AI 비용 한도에 도달해 호출을 막습니다 requestId={} task={} day={} month={}", requestId, task,
                    day, month);
            recordBlocked(requestId, task, source, provider, AiBlockReason.BUDGET_EXCEEDED);
            return Reservation.blocked(AiBlockReason.BUDGET_EXCEEDED);
        }
        return Reservation.granted(callId);
    }

    @Override
    public void settle(long callId, BigDecimal actualWon, int inputTokens, int outputTokens, long latencyMillis,
            String outcome) {
        close(callId, "SETTLED", actualWon, inputTokens, outputTokens, latencyMillis, outcome);
    }

    @Override
    public void release(long callId, String outcome) {
        close(callId, "RELEASED", BigDecimal.ZERO, 0, 0, 0, outcome);
    }

    @Override
    public void recordBlocked(String requestId, AiTask task, AiSource source, AiProvider provider,
            AiBlockReason reason) {
        try {
            jdbcTemplate.update("INSERT INTO ai_call_record (request_id, task_name, source_name, provider, status, "
                            + "outcome, estimated_won, created_at) VALUES (?, ?, ?, ?, 'BLOCKED', ?, 0, NOW(6))",
                    requestId, task.name(), source == null ? null : source.name(),
                    provider == null ? null : provider.name(), reason.name());
        } catch (RuntimeException e) {
            log.error("AI 차단 기록을 남기지 못했습니다 requestId={} reason={} 예외={}", requestId, reason,
                    e.getClass().getName());
        }
    }

    public int reclaimStaleReservations() {
        long seconds = Math.max(1, properties.getBudget().getStaleReservation().toSeconds());
        List<Long> stale;
        try {
            stale = jdbcTemplate.queryForList("SELECT call_id FROM ai_call_record WHERE status = 'RESERVED' "
                    + "AND created_at < NOW(6) - INTERVAL ? SECOND ORDER BY call_id LIMIT 100", Long.class, seconds);
        } catch (RuntimeException e) {
            log.error("오래된 AI 비용 예약을 찾지 못했습니다 예외={}", e.getClass().getName());
            return 0;
        }
        int reclaimed = 0;
        for (Long callId : stale) {
            if (close(callId, "SETTLED", null, 0, 0, 0, "RECLAIMED")) {
                reclaimed++;
            }
        }
        if (reclaimed > 0) {
            log.warn("멈춘 호출의 비용 예약을 예상 비용으로 정산했습니다 count={}", reclaimed);
        }
        return reclaimed;
    }

    public Map<String, Object> snapshot() {
        String day = dayKey();
        String month = monthKey();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("day", period(day, properties.getBudget().getDailyLimitWon()));
        result.put("month", period(month, properties.getBudget().getMonthlyLimitWon()));
        result.put("warnRatio", properties.getBudget().getWarnRatio());
        return result;
    }

    private Map<String, Object> period(String key, BigDecimal limit) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT used_won, reserved_won FROM ai_budget_usage WHERE period_key = ?", key);
        BigDecimal used = rows.isEmpty() ? BigDecimal.ZERO : (BigDecimal) rows.get(0).get("used_won");
        BigDecimal reserved = rows.isEmpty() ? BigDecimal.ZERO : (BigDecimal) rows.get(0).get("reserved_won");
        Map<String, Object> period = new LinkedHashMap<>();
        period.put("key", key);
        period.put("usedWon", used);
        period.put("reservedWon", reserved);
        period.put("limitWon", limit);
        period.put("ratio", ratio(used.add(reserved), limit));
        return period;
    }

    private boolean close(long callId, String newStatus, BigDecimal actualWon, int inputTokens, int outputTokens,
            long latencyMillis, String outcome) {
        try {
            Boolean closed = transactionTemplate.execute(status -> {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT day_key, month_key, estimated_won "
                        + "FROM ai_call_record WHERE call_id = ? AND status = 'RESERVED' FOR UPDATE", callId);
                if (rows.isEmpty()) {
                    return false;
                }
                Map<String, Object> row = rows.get(0);
                BigDecimal estimated = (BigDecimal) row.get("estimated_won");
                BigDecimal actual = actualWon == null ? estimated : actualWon;
                jdbcTemplate.update("UPDATE ai_call_record SET status = ?, actual_won = ?, input_tokens = ?, "
                                + "output_tokens = ?, latency_millis = ?, outcome = ?, settled_at = NOW(6) "
                                + "WHERE call_id = ?",
                        newStatus, actual, inputTokens, outputTokens, latencyMillis, outcome, callId);
                jdbcTemplate.update("UPDATE ai_budget_usage SET reserved_won = GREATEST(reserved_won - ?, 0), "
                                + "used_won = used_won + ?, updated_at = NOW(6) WHERE period_key IN (?, ?)",
                        estimated, actual, row.get("month_key"), row.get("day_key"));
                return true;
            });
            refreshRatiosQuietly();
            return Boolean.TRUE.equals(closed);
        } catch (RuntimeException e) {
            log.error("AI 비용 정산에 실패했습니다 callId={} 예외={} 결과=예약은 나중에 예상 비용으로 정산됨",
                    callId, e.getClass().getName());
            return false;
        }
    }

    private void refreshRatiosQuietly() {
        try {
            refreshRatios();
        } catch (RuntimeException e) {
            log.warn("AI 비용 사용률 지표를 갱신하지 못했습니다 예외={}", e.getClass().getName());
        }
    }

    private void refreshRatios() {
        AiProperties.Budget budget = properties.getBudget();
        String day = dayKey();
        String month = monthKey();
        double currentDay = currentRatio(day, budget.getDailyLimitWon());
        double currentMonth = currentRatio(month, budget.getMonthlyLimitWon());
        dayRatio.set(currentDay);
        monthRatio.set(currentMonth);
        warnIfNeeded(day, currentDay);
        warnIfNeeded(month, currentMonth);
    }

    private double currentRatio(String key, BigDecimal limit) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT used_won + reserved_won AS total FROM ai_budget_usage WHERE period_key = ?", key);
        if (rows.isEmpty()) {
            return 0.0;
        }
        return ratio((BigDecimal) rows.get(0).get("total"), limit);
    }

    private void warnIfNeeded(String key, double ratio) {
        if (ratio >= properties.getBudget().getWarnRatio() && warnedPeriods.add(key)) {
            log.warn("AI 비용 경고 기간={} 사용률={} 경고기준={} 조치=관리자 화면에서 사용량 확인", key,
                    String.format("%.2f", ratio), properties.getBudget().getWarnRatio());
        }
    }

    private static double ratio(BigDecimal total, BigDecimal limit) {
        if (limit == null || limit.signum() <= 0) {
            return 1.0;
        }
        return total.divide(limit, 4, RoundingMode.HALF_UP).doubleValue();
    }

    private void ensurePeriod(String key, String type) {
        jdbcTemplate.update("INSERT INTO ai_budget_usage (period_key, period_type, used_won, reserved_won, updated_at) "
                + "VALUES (?, ?, 0, 0, NOW(6)) ON DUPLICATE KEY UPDATE period_key = period_key", key, type);
    }

    private boolean reservePeriod(String key, BigDecimal amount, BigDecimal limit) {
        return jdbcTemplate.update("UPDATE ai_budget_usage SET reserved_won = reserved_won + ?, updated_at = NOW(6) "
                + "WHERE period_key = ? AND used_won + reserved_won + ? <= ?", amount, key, amount, limit) == 1;
    }

    private Long insertReserved(String requestId, AiTask task, AiSource source, AiProvider provider, String day,
            String month, BigDecimal estimatedWon) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("INSERT INTO ai_call_record (request_id, "
                    + "task_name, source_name, provider, status, day_key, month_key, estimated_won, created_at) "
                    + "VALUES (?, ?, ?, ?, 'RESERVED', ?, ?, ?, NOW(6))", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, requestId);
            statement.setString(2, task.name());
            statement.setString(3, source == null ? null : source.name());
            statement.setString(4, provider.name());
            statement.setString(5, day);
            statement.setString(6, month);
            statement.setBigDecimal(7, estimatedWon);
            return statement;
        }, keyHolder);
        return keyHolder.getKey() == null ? null : keyHolder.getKey().longValue();
    }

    private ZoneId zone() {
        return ZoneId.of(properties.getBudget().getZone());
    }
}
