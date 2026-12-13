package com.sleekydz86.emrclinical.audit.analytics.repository;

import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditDailyResponse;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditUserResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

@Repository
@Profile("clickhouse")
public class ReadAuditAnalyticsRepository {

    private static final String DAILY_SQL = """
            SELECT
                metric_date,
                sum(read_count) AS read_count,
                uniqExact(user_id) AS user_count
            FROM analytics_read_audit_daily
            WHERE metric_date BETWEEN :startDate AND :endDate
            GROUP BY metric_date
            ORDER BY metric_date
            """;

    private static final String USER_SQL = """
            SELECT
                user_id,
                sum(read_count) AS read_count,
                sum(unique_target_count) AS unique_target_count
            FROM analytics_read_audit_daily
            WHERE metric_date BETWEEN :startDate AND :endDate
            GROUP BY user_id
            ORDER BY read_count DESC, user_id ASC
            LIMIT :limit
            """;

    private final NamedParameterJdbcTemplate template;

    public ReadAuditAnalyticsRepository(
            @Qualifier("treatmentClickhouseNamedParameterJdbcTemplate") NamedParameterJdbcTemplate template) {
        this.template = template;
    }

    public List<ReadAuditDailyResponse> findDaily(LocalDate startDate, LocalDate endDate) {
        return template.query(
                DAILY_SQL,
                dateParams(startDate, endDate),
                (rs, rowNum) -> new ReadAuditDailyResponse(
                        rs.getDate("metric_date").toLocalDate(),
                        rs.getLong("read_count"),
                        rs.getLong("user_count")));
    }

    public List<ReadAuditUserResponse> findTopUsers(LocalDate startDate, LocalDate endDate, int limit) {
        return template.query(
                USER_SQL,
                dateParams(startDate, endDate).addValue("limit", limit),
                (rs, rowNum) -> new ReadAuditUserResponse(
                        rs.getLong("user_id"),
                        rs.getLong("read_count"),
                        rs.getLong("unique_target_count")));
    }

    private MapSqlParameterSource dateParams(LocalDate startDate, LocalDate endDate) {
        return new MapSqlParameterSource()
                .addValue("startDate", Date.valueOf(startDate))
                .addValue("endDate", Date.valueOf(endDate));
    }
}
