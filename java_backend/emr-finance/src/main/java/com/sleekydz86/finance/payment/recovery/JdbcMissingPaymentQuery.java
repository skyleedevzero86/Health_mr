package com.sleekydz86.finance.payment.recovery;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;

@Component
public class JdbcMissingPaymentQuery implements MissingPaymentQuery {

    private final JdbcTemplate jdbcTemplate;

    public JdbcMissingPaymentQuery(@Qualifier("mysqlDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public List<MissingPayment> find(int limit, int graceMinutes, int maxAttempts, int lookbackDays) {
        return jdbcTemplate.query(
                "SELECT t.treatment_id, t.intt_cd FROM treatments t "
                        + "LEFT JOIN payment p ON p.treatment_id = t.treatment_id "
                        + "LEFT JOIN payment_recovery_attempt a ON a.treatment_id = t.treatment_id "
                        + "WHERE t.treatment_status = 'COMPLETED' AND p.payment_id IS NULL "
                        + "AND t.intt_cd IS NOT NULL "
                        + "AND (a.treatment_id IS NULL OR a.attempts < ?) "
                        + "AND t.treatment_end_time < NOW() - INTERVAL ? MINUTE "
                        + "AND t.treatment_end_time >= NOW() - INTERVAL ? DAY "
                        + "ORDER BY t.treatment_id LIMIT ?",
                (rs, rowNum) -> new MissingPayment(rs.getLong("treatment_id"), rs.getString("intt_cd")),
                maxAttempts, graceMinutes, lookbackDays, limit);
    }
}
