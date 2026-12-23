package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.EnabledWhenContainersAllowed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("performance")
@EnabledWhenContainersAllowed
@Testcontainers(disabledWithoutDocker = true)
class SqlIndexWriteCostMySqlTest {

    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");
    private static final int ROWS = 200_000;
    private static final int UPDATES = 20_000;
    private static final int RUNS = 3;

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("write_cost")
            .withUsername("test")
            .withPassword("test")
            .withCommand("--innodb-buffer-pool-size=536870912");

    private record Result(String scenario, String phase, double medianMillis) {
    }

    @Test
    @DisplayName("인덱스를 추가하기 전과 후의 쓰기 시간을 같은 조건으로 잰다")
    void measureWriteCost() throws Exception {
        // given
        try (Connection connection = connect()) {
            createTables(connection);
            List<Result> results = new ArrayList<>();

            // when
            results.addAll(measurePhase(connection, "인덱스 없음"));
            runMigration(connection, "V11__Add_payment_lookup_indexes.sql");
            runMigration(connection, "V13__Add_audit_log_entity_index.sql");
            results.addAll(measurePhase(connection, "인덱스 있음"));

            // then
            assertThat(indexCount(connection, "payment")).isGreaterThanOrEqualTo(3);
            assertThat(indexCount(connection, "audit_log")).isGreaterThanOrEqualTo(2);
            assertThat(results).hasSize(6);
            writeReport(results);
        }
    }

    private List<Result> measurePhase(Connection connection, String phase) throws SQLException {
        List<Double> paymentInsert = new ArrayList<>();
        List<Double> paymentUpdate = new ArrayList<>();
        List<Double> auditInsert = new ArrayList<>();
        for (int run = 0; run < RUNS; run++) {
            truncate(connection);
            paymentInsert.add(timed(() -> insertPayments(connection)));
            paymentUpdate.add(timed(() -> updatePaymentStatus(connection)));
            auditInsert.add(timed(() -> insertAudit(connection)));
        }
        return List.of(
                new Result("수납 20만 건 추가", phase, median(paymentInsert)),
                new Result("수납 상태 2만 건 변경", phase, median(paymentUpdate)),
                new Result("감사 20만 건 추가", phase, median(auditInsert)));
    }

    private void insertPayments(Connection connection) throws SQLException {
        Random random = new Random(7);
        LocalDateTime base = LocalDateTime.now().minusDays(400);
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO payment (payment_date, payment_status, amount) VALUES (?, ?, ?)")) {
            for (int i = 0; i < ROWS; i++) {
                statement.setTimestamp(1, Timestamp.valueOf(base.plusSeconds(random.nextInt(400 * 86400))));
                statement.setString(2, i % 50 == 0 ? "UNPAID" : "PAID");
                statement.setLong(3, 1000L + i);
                statement.addBatch();
                if (i % 2000 == 1999) {
                    statement.executeBatch();
                    connection.commit();
                }
            }
            statement.executeBatch();
            connection.commit();
        }
        connection.setAutoCommit(true);
    }

    private void updatePaymentStatus(Connection connection) throws SQLException {
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE payment SET payment_status = ? WHERE payment_id = ?")) {
            for (int i = 1; i <= UPDATES; i++) {
                statement.setString(1, i % 2 == 0 ? "CANCELLED" : "PAID");
                statement.setLong(2, (long) i * 7);
                statement.executeUpdate();
                if (i % 500 == 0) {
                    connection.commit();
                }
            }
            connection.commit();
        }
        connection.setAutoCommit(true);
    }

    private void insertAudit(Connection connection) throws SQLException {
        Random random = new Random(11);
        LocalDateTime base = LocalDateTime.now().minusDays(30);
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO audit_log (user_id, action_type, entity_type, entity_id, created_at) VALUES (?, 'READ', ?, ?, ?)")) {
            for (int i = 0; i < ROWS; i++) {
                statement.setLong(1, 1 + random.nextInt(50));
                statement.setString(2, i % 3 == 0 ? "Patient" : "Prescription");
                statement.setString(3, String.valueOf(random.nextInt(50_000)));
                statement.setTimestamp(4, Timestamp.valueOf(base.plusSeconds(i)));
                statement.addBatch();
                if (i % 2000 == 1999) {
                    statement.executeBatch();
                    connection.commit();
                }
            }
            statement.executeBatch();
            connection.commit();
        }
        connection.setAutoCommit(true);
    }

    private interface Work {
        void run() throws SQLException;
    }

    private static double timed(Work work) throws SQLException {
        long start = System.nanoTime();
        work.run();
        return (System.nanoTime() - start) / 1_000_000.0;
    }

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl() + "?rewriteBatchedStatements=true",
                MYSQL.getUsername(), MYSQL.getPassword());
    }

    private static void createTables(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE payment (payment_id BIGINT NOT NULL AUTO_INCREMENT, "
                    + "payment_date DATETIME(6) NOT NULL, payment_status VARCHAR(20) NOT NULL, amount BIGINT NOT NULL, "
                    + "PRIMARY KEY (payment_id)) ENGINE=InnoDB");
            statement.execute("CREATE TABLE audit_log (id BIGINT NOT NULL AUTO_INCREMENT, user_id BIGINT, "
                    + "action_type VARCHAR(20), entity_type VARCHAR(50), entity_id VARCHAR(100), "
                    + "created_at DATETIME(6) NOT NULL, PRIMARY KEY (id)) ENGINE=InnoDB");
        }
    }

    private static void truncate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE TABLE payment");
            statement.execute("TRUNCATE TABLE audit_log");
        }
    }

    private static void runMigration(Connection connection, String file) throws Exception {
        StringBuilder body = new StringBuilder();
        for (String line : Files.readAllLines(MIGRATIONS.resolve(file), StandardCharsets.UTF_8)) {
            if (!line.stripLeading().startsWith("--")) {
                body.append(line).append('\n');
            }
        }
        try (Statement statement = connection.createStatement()) {
            for (String sql : body.toString().split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql);
                }
            }
        }
    }

    private static int indexCount(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name = ?")) {
            statement.setString(1, table);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static void writeReport(List<Result> results) throws Exception {
        StringBuilder report = new StringBuilder("# 인덱스 쓰기 비용 측정\n\n");
        report.append("수납과 감사 표에 인덱스를 붙이기 전후의 쓰기 시간이다. 중앙값 ms. ")
                .append(RUNS).append("회 반복.\n\n| 작업 | 인덱스 없음 | 인덱스 있음 | 증가 |\n|---|---:|---:|---:|\n");
        for (int i = 0; i < 3; i++) {
            Result before = results.get(i);
            Result after = results.get(i + 3);
            report.append(String.format("| %s | %.0f | %.0f | %+.0f%% |%n", before.scenario(), before.medianMillis(),
                    after.medianMillis(), (after.medianMillis() / before.medianMillis() - 1) * 100));
        }
        Path out = Path.of("build", "sql-index-write-cost.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
    }
}
