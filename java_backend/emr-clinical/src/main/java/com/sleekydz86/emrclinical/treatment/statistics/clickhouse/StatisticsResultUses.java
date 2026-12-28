package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
public class StatisticsResultUses implements AutoCloseable {

    static final Duration CHECK_INTERVAL = Duration.ofSeconds(10);
    static final Duration CHECK_LIMIT = Duration.ofDays(1);

    private static final int CLOSE_WAIT_SECONDS = 3;
    private static final int GATE_ATTEMPTS = 20;
    private static final int GATE_PAUSE_MILLIS = 100;
    private static final int LOCKED_NOWAIT = 3572;
    private static final int CHECK_SIZE = 500;
    private static final String GATE_SQL = "SELECT basis FROM statistics_cleanup_gate WHERE basis = ? FOR SHARE NOWAIT";
    private static final String CLOSED_SQL = "SELECT result_no FROM statistics_result_cleanup WHERE result_no = ? FOR SHARE";
    private static final String REGISTER_SQL = """
            INSERT INTO statistics_result_use (use_id, result_no, app_run, host, process_id, state, sent_count, started_at)
            VALUES (?, ?, ?, ?, ?, 'USING', 0, NOW(6))
            """;
    private static final String ENDING_SQL = "UPDATE statistics_result_use SET state = 'ENDING', sent_count = ? WHERE use_id = ?";
    private static final String REMOVE_SQL = "DELETE FROM statistics_result_use WHERE use_id = ?";
    private static final String ENDED_SQL = """
            SELECT DISTINCT query_id
            FROM system.query_log
            WHERE event_date >= toDate(fromUnixTimestamp(:since)) - 1
              AND type != 'QueryStart'
              AND query_id IN (:ids)
              AND query_id NOT IN (SELECT query_id FROM system.processes)
            """;

    private final JdbcTemplate mysql;
    private final TransactionTemplate transaction;
    private final NamedParameterJdbcTemplate clickHouse;
    private final String appRun = UUID.randomUUID().toString();
    private final String host = hostName();
    private final long processId = ProcessHandle.current().pid();
    private final Set<StatisticsUse> waiting = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("statistics-use").factory());

    public StatisticsResultUses(JdbcTemplate mysql, TransactionTemplate transaction, NamedParameterJdbcTemplate clickHouse) {
        this.mysql = mysql;
        this.transaction = transaction;
        this.clickHouse = clickHouse;
        cleaner.scheduleWithFixedDelay(this::settleWaiting, CHECK_INTERVAL.toMillis(), CHECK_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
    }

    boolean register(StatisticsUse use, String basis, long resultNo) {
        use.tryRegister();
        for (int attempt = 1; ; attempt++) {
            try {
                return Boolean.TRUE.equals(transaction.execute(status -> registerOnce(use, basis, resultNo)));
            } catch (DataAccessException | TransactionException e) {
                if (!gateIsHeld(e) || attempt == GATE_ATTEMPTS) {
                    throw unavailable(e);
                }
            }
            pause();
        }
    }

    private boolean registerOnce(StatisticsUse use, String basis, long resultNo) {
        if (mysql.queryForList(GATE_SQL, String.class, basis).isEmpty()) {
            throw unavailable(null);
        }
        if (!mysql.queryForList(CLOSED_SQL, Long.class, resultNo).isEmpty()) {
            return false;
        }
        mysql.update(REGISTER_SQL, use.id(), resultNo, appRun, host, processId);
        return true;
    }

    private static boolean gateIsHeld(Throwable error) {
        return error.getCause() instanceof SQLException cause && cause.getErrorCode() == LOCKED_NOWAIT;
    }

    private static void pause() {
        try {
            Thread.sleep(GATE_PAUSE_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable(e);
        }
    }

    void finish(StatisticsUse use) {
        if (!use.registerTried()) {
            return;
        }
        waiting.add(use);
        try {
            cleaner.execute(() -> settle(use));
        } catch (RejectedExecutionException e) {
            log.warn("앱을 끄는 중이라 사용 중 표시를 남깁니다: 표시={}", use.id());
        }
    }

    void settleWaiting() {
        long oldest = Instant.now().minus(CHECK_LIMIT).getEpochSecond();
        waiting.removeIf(use -> use.marked() && use.startedAt() < oldest);
        try {
            List<String> open = waiting.stream().flatMap(use -> use.open().stream()).toList();
            long since = waiting.stream().mapToLong(StatisticsUse::startedAt).min().orElse(0);
            for (int from = 0; from < open.size(); from += CHECK_SIZE) {
                MapSqlParameterSource part = new MapSqlParameterSource("ids", open.subList(from, Math.min(from + CHECK_SIZE, open.size())))
                        .addValue("since", since);
                for (String queryId : clickHouse.query(ENDED_SQL, part, (rs, rowNum) -> rs.getString("query_id"))) {
                    waiting.forEach(use -> use.ended(queryId));
                }
            }
        } catch (RuntimeException e) {
            log.warn("ClickHouse 조회가 끝났는지 확인하지 못해 사용 중 표시를 그대로 둡니다: {}", e.getMessage());
        }
        for (StatisticsUse use : waiting) {
            if (!settle(use)) {
                return;
            }
        }
    }

    private boolean settle(StatisticsUse use) {
        try {
            if (use.open().isEmpty()) {
                mysql.update(REMOVE_SQL, use.id());
                waiting.remove(use);
            } else if (!use.marked()) {
                mysql.update(ENDING_SQL, use.sent(), use.id());
                use.mark();
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("사용 중 표시를 고치지 못해 잠시 뒤 다시 합니다: 표시={}, {}", use.id(), e.getMessage());
            return false;
        }
    }

    @Override
    public void close() {
        cleaner.shutdown();
        try {
            if (!cleaner.awaitTermination(CLOSE_WAIT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("앱을 끄는 동안 정리하지 못한 사용 중 표시를 남깁니다");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static BaseException unavailable(Throwable cause) {
        return new BaseException(ErrorCode.STATISTICS_UNAVAILABLE,
                "수납 통계를 읽는 중이라는 표시를 남기지 못해 조회하지 않았습니다. 잠시 뒤 다시 조회해 주세요.", cause);
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "";
        }
    }
}
