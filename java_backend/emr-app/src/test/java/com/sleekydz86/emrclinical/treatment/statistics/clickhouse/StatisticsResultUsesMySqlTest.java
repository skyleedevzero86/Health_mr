package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.MySqlTarget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@EnabledOnMySqlTarget
class StatisticsResultUsesMySqlTest {

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("statistics_result_use")
            .withUsername("test")
            .withPassword("test");

    private static final String BASIS = "billed-by-created-date.received-by-transaction-date.v1";
    private static final String LOCK_GATE = "SELECT basis FROM statistics_cleanup_gate WHERE basis = '" + BASIS + "' FOR UPDATE NOWAIT";
    private static final String CLOSE = "INSERT INTO statistics_result_cleanup (result_no, state, closed_at, done_by) VALUES (7, 'CLOSED', NOW(6), '정리 담당')";

    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private StatisticsResultUses uses;

    @BeforeEach
    void setUp() throws Exception {
        MYSQL.recreateDatabase();
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (int turn = 0; turn < 2; turn++) {
            new ResourceDatabasePopulator(new FileSystemResource(MigrationSql.upgrade("create_statistics_result_use_tables"))).execute(dataSource);
        }
        uses = new StatisticsResultUses(jdbc, new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                mock(NamedParameterJdbcTemplate.class));
    }

    @AfterEach
    void close() {
        uses.close();
    }

    @Test
    @DisplayName("닫기가 먼저 저장되면 그 번호로는 등록되지 않는다")
    void closedNumberIsRefused() {
        // given
        jdbc.update(CLOSE);

        // when
        boolean registered = uses.register(new StatisticsUse(), BASIS, 7);

        // then
        assertThat(registered).isFalse();
        assertThat(uses.register(new StatisticsUse(), BASIS, 8)).isTrue();
        assertThat(jdbc.queryForList("SELECT result_no FROM statistics_result_use", Long.class)).containsExactly(8L);
    }

    @Test
    @DisplayName("등록이 먼저 저장되면 문을 잡은 닫기 쪽에 그 표시가 보이고 요청이 끝나면 사라진다")
    void registeredUseIsSeenByCloser() throws Exception {
        // given
        StatisticsUse use = new StatisticsUse();
        assertThat(uses.register(use, BASIS, 7)).isTrue();

        // when
        // then
        try (Connection closer = closer(); Statement statement = closer.createStatement()) {
            statement.execute(LOCK_GATE);
            assertThat(used(statement)).isEqualTo(1);
            closer.rollback();
        }
        uses.finish(use);
        for (int i = 0; i < 50 && !jdbc.queryForList("SELECT use_id FROM statistics_result_use").isEmpty(); i++) {
            TimeUnit.MILLISECONDS.sleep(100);
        }
        assertThat(jdbc.queryForList("SELECT use_id FROM statistics_result_use")).isEmpty();
    }

    @Test
    @DisplayName("닫기가 문을 쥔 동안에는 등록되지 않고 닫기가 저장되면 거절되며 문을 오래 쥐면 503 이다")
    void registrationWaitsForCloser() throws Exception {
        // given
        try (Connection closer = closer(); Statement statement = closer.createStatement()) {
            statement.execute(LOCK_GATE);
            assertThatThrownBy(() -> uses.register(new StatisticsUse(), BASIS, 7)).isInstanceOf(BaseException.class);
            CompletableFuture<Boolean> request = CompletableFuture.supplyAsync(() -> uses.register(new StatisticsUse(), BASIS, 7));
            TimeUnit.MILLISECONDS.sleep(300);
            assertThat(request).isNotDone();

            // when
            statement.executeUpdate(CLOSE);
            closer.commit();

            // then
            assertThat(request.get(5, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(jdbc.queryForList("SELECT use_id FROM statistics_result_use")).isEmpty();
        assertThat(jdbc.queryForList("SELECT CONCAT(basis, ' ', auto_enabled) FROM statistics_cleanup_gate", String.class)).isEqualTo(List.of(BASIS + " 0"));
    }

    private Connection closer() throws SQLException {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        return connection;
    }

    private static int used(Statement statement) throws SQLException {
        try (var rows = statement.executeQuery("SELECT COUNT(*) FROM statistics_result_use WHERE result_no = 7 FOR SHARE")) {
            rows.next();
            return rows.getInt(1);
        }
    }
}
