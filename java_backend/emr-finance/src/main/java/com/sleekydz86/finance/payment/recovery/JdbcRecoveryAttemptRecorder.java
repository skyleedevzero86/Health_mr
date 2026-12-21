package com.sleekydz86.finance.payment.recovery;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

@Component
public class JdbcRecoveryAttemptRecorder implements RecoveryAttemptRecorder {

    private final JdbcTemplate jdbcTemplate;

    public JdbcRecoveryAttemptRecorder(@Qualifier("mysqlDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public void recordFailure(Long treatmentId, String institutionCode, String errorType) {
        jdbcTemplate.update(
                "INSERT INTO payment_recovery_attempt (treatment_id, intt_cd, attempts, last_error_type, last_attempt_at) "
                        + "VALUES (?, ?, 1, ?, NOW(6)) "
                        + "ON DUPLICATE KEY UPDATE attempts = attempts + 1, last_error_type = VALUES(last_error_type), "
                        + "last_attempt_at = VALUES(last_attempt_at)",
                treatmentId, institutionCode, errorType);
    }
}
