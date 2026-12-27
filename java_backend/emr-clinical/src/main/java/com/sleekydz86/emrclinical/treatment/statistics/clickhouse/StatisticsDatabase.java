package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;

public class StatisticsDatabase implements AutoCloseable {

    private static final String INSTITUTION_CONDITION = "intt_cd = :inttCd";
    private static final Duration DELAY_LIMIT = Duration.ofMinutes(5);
    private static final String REFLECTION_SQL = """
            SELECT toUnixTimestamp(max(started_at)) AS reflected, toUnixTimestamp(now()) AS checked
            FROM etl_job_execution
            WHERE job_name = 'sync_statistics'
              AND status = 'SUCCESS'
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public StatisticsDatabase(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public StatisticsReflection reflection() {
        TenantContext.requireTenantId();
        Times times = read(() -> jdbc.query(REFLECTION_SQL, new MapSqlParameterSource(),
                (rs, rowNum) -> new Times(rs.getLong("reflected"), rs.getLong("checked")))).getFirst();
        if (times.reflected() == 0) {
            throw new BaseException(ErrorCode.STATISTICS_UNAVAILABLE, "통계 자료를 아직 한 번도 모으지 않았습니다. 관리자에게 알려 주세요.");
        }
        return new StatisticsReflection(
                LocalDateTime.ofInstant(Instant.ofEpochSecond(times.reflected()), ZoneId.systemDefault()),
                times.checked() - times.reflected() > DELAY_LIMIT.toSeconds());
    }

    public <T> List<T> query(String sql, LocalDate startDate, LocalDate endDate, RowMapper<T> mapper) {
        if (!sql.contains(INSTITUTION_CONDITION)) {
            throw new IllegalStateException("병원 조건이 없는 통계 조회는 실행하지 않습니다.");
        }
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("inttCd", TenantContext.requireTenantId())
                .addValue("startDate", startDate.toString())
                .addValue("endDate", endDate.toString());
        return read(() -> jdbc.query(sql, parameters, mapper));
    }

    @Override
    public void close() {
        if (jdbc.getJdbcTemplate().getDataSource() instanceof HikariDataSource pool) {
            pool.close();
        }
    }

    private static <T> List<T> read(Supplier<List<T>> query) {
        try {
            return query.get();
        } catch (DataAccessException e) {
            throw new BaseException(ErrorCode.STATISTICS_UNAVAILABLE, ErrorCode.STATISTICS_UNAVAILABLE.getMessage(), e);
        }
    }

    private record Times(long reflected, long checked) {
    }
}
