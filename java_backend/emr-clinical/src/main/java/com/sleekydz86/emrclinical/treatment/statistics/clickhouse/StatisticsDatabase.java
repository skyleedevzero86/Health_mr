package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.clickhouse.client.api.ClientConfigProperties;
import com.clickhouse.client.api.ClientFaultCause;
import com.clickhouse.client.api.ServerException;
import com.clickhouse.client.api.query.QuerySettings;
import com.clickhouse.jdbc.ConnectionImpl;
import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import javax.sql.DataSource;
import java.net.ConnectException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public class StatisticsDatabase implements AutoCloseable {

    public static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private static final int PICK_ATTEMPTS = 2;
    private static final String INSTITUTION_CONDITION = "intt_cd = :inttCd";
    private static final Duration DELAY_LIMIT = Duration.ofMinutes(5);
    private static final String REFLECTION_SQL = """
            SELECT toUnixTimestamp(max(started_at)) AS reflected, toUnixTimestamp(now()) AS checked
            FROM etl_job_execution
            WHERE job_name = 'sync_statistics'
              AND status = 'SUCCESS'
            """;

    private static final String LOAD_STATE_SQL = """
            SELECT toUnixTimestamp(maxIf(started_at, status = 'SUCCESS' AND job_name <> 'sync_payment_statistics')) AS succeeded,
                   countIf(status = 'FAILED' AND started_at > now() - INTERVAL 1 DAY) AS failed
            FROM etl_job_execution
            WHERE job_name IN ('sync_statistics', 'sync_statistics_all', 'sync_payment_statistics')
            """;

    private static final String PAYMENT_RESULT_SQL = """
            SELECT result_no,
                   intDiv(maxIf(read_at, full_read_at > 0) OVER (PARTITION BY result_no), 1000000) AS reflected,
                   toUnixTimestamp(now()) AS checked
            FROM analytics_payment_result
            WHERE basis = :basis
            ORDER BY read_at DESC, result_no DESC
            LIMIT 1
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final DataSource singleSend;
    private final StatisticsResultUses uses;

    public StatisticsDatabase(NamedParameterJdbcTemplate jdbc, DataSource singleSend, StatisticsResultUses uses) {
        this.jdbc = jdbc;
        this.singleSend = singleSend;
        this.uses = uses;
    }

    public StatisticsReflection reflection() {
        TenantContext.requireTenantId();
        Times times = read(() -> jdbc.query(REFLECTION_SQL, new MapSqlParameterSource(),
                (rs, rowNum) -> new Times(rs.getLong("reflected"), rs.getLong("checked")))).getFirst();
        if (times.reflected() == 0) {
            throw new BaseException(ErrorCode.STATISTICS_UNAVAILABLE, "통계 자료를 아직 한 번도 모으지 않았습니다. 관리자에게 알려 주세요.");
        }
        return times.reflection();
    }

    public StatisticsLoadState loadState() {
        return read(() -> jdbc.query(LOAD_STATE_SQL, new MapSqlParameterSource(),
                (rs, rowNum) -> new StatisticsLoadState(rs.getLong("succeeded"), rs.getLong("failed")))).getFirst();
    }

    public StatisticsResult paymentResult(String basis) {
        TenantContext.requireTenantId();
        StatisticsDeadline deadline = StatisticsDeadline.current();
        if (deadline == null) {
            throw new IllegalStateException("요청 시간 제한 없이 수납 통계를 읽지 않습니다.");
        }
        StatisticsUse use = new StatisticsUse();
        deadline.whenDone(() -> uses.finish(use));
        for (int attempt = 0; attempt < PICK_ATTEMPTS; attempt++) {
            StatisticsResult result = latestPaymentResult(basis);
            if (deadline.run(() -> uses.register(use, basis, result.number()), () -> {
            })) {
                deadline.use(use);
                return result;
            }
        }
        throw new BaseException(ErrorCode.STATISTICS_UNAVAILABLE, "수납 통계 결과를 바꾸는 중입니다. 잠시 뒤 다시 조회해 주세요.");
    }

    private StatisticsResult latestPaymentResult(String basis) {
        return read(() -> select(PAYMENT_RESULT_SQL, new MapSqlParameterSource("basis", basis),
                (rs, rowNum) -> new StatisticsResult(rs.getLong("result_no"),
                        new Times(rs.getLong("reflected"), rs.getLong("checked")).reflection())))
                .stream()
                .findFirst()
                .orElseThrow(() -> new BaseException(ErrorCode.STATISTICS_UNAVAILABLE,
                        "지금 기준으로 검증을 마친 수납 통계가 아직 없습니다. 관리자에게 알려 주세요."));
    }

    public <T> List<T> query(String sql, LocalDate startDate, LocalDate endDate, RowMapper<T> mapper) {
        if (!sql.contains(INSTITUTION_CONDITION)) {
            throw new IllegalStateException("병원 조건이 없는 통계 조회는 실행하지 않습니다.");
        }
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("inttCd", TenantContext.requireTenantId())
                .addValue("startDate", startDate.toString())
                .addValue("endDate", endDate.toString());
        return read(() -> select(sql, parameters, mapper));
    }

    private <T> List<T> select(String sql, MapSqlParameterSource parameters, RowMapper<T> mapper) {
        StatisticsDeadline deadline = StatisticsDeadline.current();
        if (deadline == null) {
            return jdbc.query(sql, parameters, mapper);
        }
        Borrowed borrowed = new Borrowed(singleSend);
        StatisticsUse use = deadline.use();
        return deadline.run(() -> {
            Connection connection = borrowed.take();
            try {
                long millis = Math.clamp(deadline.remaining().toMillis(), 1, READ_TIMEOUT.toMillis());
                String limited = sql + " SETTINGS max_execution_time = " + millis / 1000.0;
                NamedParameterJdbcTemplate once = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
                return sendOnce(connection, deadline, use, () -> once.query(limited, parameters, mapper));
            } finally {
                borrowed.release();
            }
        }, borrowed::discard);
    }

    private static <T> T sendOnce(Connection connection, StatisticsDeadline deadline, StatisticsUse use, Supplier<T> query) {
        ConnectionImpl driver;
        try {
            driver = connection.unwrap(ConnectionImpl.class);
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("드라이버 재시도를 끌 수 없어 조회하지 않습니다", e);
        }
        QuerySettings before = driver.getDefaultQuerySettings();
        String queryId = use == null ? UUID.randomUUID().toString() : use.send();
        driver.setDefaultQuerySettings(QuerySettings.merge(before, null)
                .setQueryId(queryId)
                .setOption(ClientConfigProperties.CLIENT_RETRY_ON_FAILURE.getKey(), EnumSet.of(ClientFaultCause.None)));
        try {
            T answer = query.get();
            if (use != null && !deadline.expired()) {
                use.ended(queryId);
            }
            return answer;
        } catch (RuntimeException e) {
            if (use != null && (cause(e, ConnectException.class) != null
                    || cause(e, ServerException.class) instanceof ServerException answer && answer.getCode() > 0)) {
                use.ended(queryId);
            }
            throw e;
        } finally {
            driver.setDefaultQuerySettings(before);
        }
    }

    private static Throwable cause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return cause;
            }
        }
        return null;
    }

    @Override
    public void close() {
        uses.close();
        closePool(singleSend);
        closePool(jdbc.getJdbcTemplate().getDataSource());
    }

    private static void closePool(DataSource source) {
        if (source instanceof HikariDataSource pool) {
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

    private static final class Borrowed {

        private final DataSource source;
        private Connection connection;

        private Borrowed(DataSource source) {
            this.source = source;
        }

        private Connection take() {
            Connection taken = DataSourceUtils.getConnection(source);
            synchronized (this) {
                connection = taken;
            }
            return taken;
        }

        private synchronized void release() {
            DataSourceUtils.releaseConnection(connection, source);
            connection = null;
        }

        private synchronized void discard() {
            if (connection != null && source instanceof HikariDataSource pool) {
                pool.evictConnection(connection);
            }
        }
    }

    private record Times(long reflected, long checked) {

        private StatisticsReflection reflection() {
            return new StatisticsReflection(
                    LocalDateTime.ofInstant(Instant.ofEpochSecond(reflected), ZoneId.systemDefault()),
                    checked - reflected > DELAY_LIMIT.toSeconds());
        }
    }
}
