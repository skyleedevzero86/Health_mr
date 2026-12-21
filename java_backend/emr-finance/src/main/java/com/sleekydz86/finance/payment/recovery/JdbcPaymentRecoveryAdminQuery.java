package com.sleekydz86.finance.payment.recovery;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class JdbcPaymentRecoveryAdminQuery implements PaymentRecoveryAdminQuery {

    private static final String FROM_WHERE =
            "FROM treatments t "
                    + "LEFT JOIN payment p ON p.treatment_id = t.treatment_id "
                    + "LEFT JOIN payment_recovery_attempt a ON a.treatment_id = t.treatment_id "
                    + "WHERE t.treatment_status = 'COMPLETED' AND p.payment_id IS NULL AND t.intt_cd = ? ";

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentRecoveryAdminQuery(@Qualifier("mysqlDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public List<RecoveryCase> list(String institutionCode, RecoveryCaseState state, int maxAttempts, int lookbackDays,
                                   int limit, int offset) {
        List<Object> args = new ArrayList<>();
        args.add(institutionCode);
        String sql = "SELECT t.treatment_id, t.treatment_end_time, COALESCE(a.attempts, 0) AS attempts, "
                + "a.last_error_type, a.last_attempt_at " + FROM_WHERE + stateCondition(state, maxAttempts, lookbackDays, args)
                + "ORDER BY t.treatment_end_time DESC, t.treatment_id DESC LIMIT ? OFFSET ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, (rs, n) -> toCase(rs, maxAttempts, lookbackDays), args.toArray());
    }

    @Override
    public long count(String institutionCode, RecoveryCaseState state, int maxAttempts, int lookbackDays) {
        List<Object> args = new ArrayList<>();
        args.add(institutionCode);
        String sql = "SELECT COUNT(*) " + FROM_WHERE + stateCondition(state, maxAttempts, lookbackDays, args);
        Long total = jdbcTemplate.queryForObject(sql, Long.class, args.toArray());
        return total == null ? 0L : total;
    }

    @Override
    public Optional<RecoveryCase> findOne(String institutionCode, Long treatmentId, int maxAttempts, int lookbackDays) {
        String sql = "SELECT t.treatment_id, t.treatment_end_time, COALESCE(a.attempts, 0) AS attempts, "
                + "a.last_error_type, a.last_attempt_at " + FROM_WHERE + "AND t.treatment_id = ?";
        return jdbcTemplate.query(sql, (rs, n) -> toCase(rs, maxAttempts, lookbackDays), institutionCode, treatmentId)
                .stream().findFirst();
    }

    private String stateCondition(RecoveryCaseState state, int maxAttempts, int lookbackDays, List<Object> args) {
        if (state == null) {
            return "";
        }
        switch (state) {
            case EXCLUDED:
                args.add(maxAttempts);
                return "AND COALESCE(a.attempts, 0) >= ? ";
            case EXPIRED:
                args.add(maxAttempts);
                args.add(lookbackDays);
                return "AND COALESCE(a.attempts, 0) < ? AND t.treatment_end_time < NOW() - INTERVAL ? DAY ";
            default:
                args.add(maxAttempts);
                args.add(lookbackDays);
                return "AND COALESCE(a.attempts, 0) < ? AND t.treatment_end_time >= NOW() - INTERVAL ? DAY ";
        }
    }

    private RecoveryCase toCase(ResultSet rs, int maxAttempts, int lookbackDays) throws SQLException {
        Timestamp end = rs.getTimestamp("treatment_end_time");
        Timestamp last = rs.getTimestamp("last_attempt_at");
        int attempts = rs.getInt("attempts");
        RecoveryCaseState state;
        if (attempts >= maxAttempts) {
            state = RecoveryCaseState.EXCLUDED;
        } else if (end != null && end.toLocalDateTime().isBefore(java.time.LocalDateTime.now().minusDays(lookbackDays))) {
            state = RecoveryCaseState.EXPIRED;
        } else {
            state = RecoveryCaseState.PENDING;
        }
        return new RecoveryCase(rs.getLong("treatment_id"), end == null ? null : end.toLocalDateTime(), attempts,
                rs.getString("last_error_type"), last == null ? null : last.toLocalDateTime(), state);
    }
}
