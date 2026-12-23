package com.sleekydz86.finance;

import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class FinanceSchemaIndexMySqlTest {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FinanceSchemaIndexMySqlTest.class);


    private static final Path MIGRATION_DIR = Path.of("..", "db", "mysql", "migration");
    private static final Path PRECHECK = Path.of("..", "db", "mysql", "precheck", "P60__Check_certificate_fee_table_before_create.sql");
    private static final Map<String, String> TWINS = Map.of(
            "certificate_fee", "parity_certificate_fee",
            "parking_exemption_pass", "parity_parking_exemption_pass",
            "parking_exemption_incident", "parity_parking_exemption_incident");
    private static final List<String> SCRIPTS = List.of("V60__Create_certificate_fee_table.sql",
            "V61__Create_parking_exemption_pass_table.sql", "V62__Create_parking_exemption_incident_table.sql");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
        registry.add("emr.certificate-fee.diagnosis-amount", () -> "20000");
        registry.add("parking.maintenance.enabled", () -> "false");
    }

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @MockitoBean
    private FinancePermissionPolicy permissionPolicy;

    @Autowired
    private DataSource dataSource;

    private Connection open() throws SQLException {
        Connection connection = dataSource.getConnection();
        DirectMySqlTestSupport.requireAllowedConnection(connection);
        return connection;
    }

    private static Map<String, TreeSet<String>> indexesOf(Connection connection, String table) throws SQLException {
        Map<String, TreeSet<String>> keys = new TreeMap<>();
        String sql = "SELECT index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name <> 'PRIMARY' GROUP BY index_name, non_unique";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    keys.computeIfAbsent("keys", k -> new TreeSet<>())
                            .add((rs.getInt(2) == 0 ? "UNIQUE " : "INDEX ") + rs.getString(1) + " (" + rs.getString(3) + ")");
                }
            }
        }
        return keys;
    }

    private static void requireEntityCreatedTables(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                     + "AND table_name IN ('certificate_fee', 'parking_exemption_pass', 'parking_exemption_incident') "
                     + "AND table_comment <> ''")) {
            rs.next();
            assertThat(rs.getLong(1)).as("엔티티가 만든 표가 아니라 마이그레이션 표가 남아 있다").isZero();
        }
    }

    private void createTwins(Connection connection) throws Exception {
        requireEntityCreatedTables(connection);
        dropTwins(connection);
        for (String script : SCRIPTS) {
            String sql = Files.readString(MIGRATION_DIR.resolve(script));
            for (Map.Entry<String, String> twin : TWINS.entrySet()) {
                sql = sql.replace("CREATE TABLE IF NOT EXISTS " + twin.getKey() + " (", "CREATE TABLE " + twin.getValue() + " (");
            }
            ScriptUtils.executeSqlScript(connection, new org.springframework.core.io.ByteArrayResource(sql.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }
    }

    private void dropTwins(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String twin : TWINS.values()) {
                statement.execute("DROP TABLE IF EXISTS " + twin);
            }
        }
    }

    @Test
    @DisplayName("엔티티로 만든 표의 색인은 마이그레이션 스크립트로 만든 표의 색인과 이름과 컬럼 순서와 유일 여부가 같다")
    void hibernateCreatedIndexesMatchMigrationCreatedIndexes() throws Exception {
        try (Connection connection = open()) {
            // given
            createTwins(connection);
            try {
                for (Map.Entry<String, String> twin : TWINS.entrySet()) {
                    // when
                    var fromEntity = indexesOf(connection, twin.getKey());
                    var fromMigration = indexesOf(connection, twin.getValue());

                    // then
                    assertThat(fromMigration).as(twin.getValue()).isNotEmpty();
                    assertThat(fromEntity).as(twin.getKey()).isEqualTo(fromMigration);
                }
            } finally {
                dropTwins(connection);
            }
        }
    }

    private static final String LATEST_FEE = "SELECT f.fee_id FROM certificate_fee f WHERE f.intt_cd='T001' AND f.doc_type='DIAGNOSIS' "
            + "AND f.certificate_id=1000 AND f.fee_id=(SELECT MAX(f2.fee_id) FROM certificate_fee f2 WHERE f2.intt_cd=f.intt_cd "
            + "AND f2.doc_type=f.doc_type AND f2.certificate_id=f.certificate_id) FOR UPDATE";
    private static final String PASS_BY_CERTIFICATE = "SELECT p.pass_id FROM parking_exemption_pass p WHERE p.intt_cd='T001' "
            + "AND p.certificate_id=1000 FOR UPDATE";

    private static long lockedRecords(Connection connection, String sql, String table) throws SQLException {
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(sql)) {
                assertThat(rs.next()).isTrue();
            }
            try (ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM performance_schema.data_locks WHERE object_schema = DATABASE() "
                    + "AND object_name = '" + table + "' AND lock_type = 'RECORD'")) {
                rs.next();
                return rs.getLong(1);
            }
        } finally {
            connection.rollback();
            connection.setAutoCommit(true);
        }
    }

    private static void seed(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION cte_max_recursion_depth = 5000");
            statement.execute("DELETE FROM certificate_fee WHERE intt_cd IN ('T001', 'T002')");
            statement.execute("DELETE FROM parking_exemption_pass WHERE intt_cd IN ('T001', 'T002')");
            statement.execute("INSERT INTO certificate_fee (intt_cd, doc_type, certificate_id, certificate_number, patient_no, billed_amount, "
                    + "policy_version, status, active_key, refund_required, version, created_by, created_at) "
                    + "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 3000) "
                    + "SELECT IF(i <= 2000, 'T001', 'T002'), 'DIAGNOSIS', i, CONCAT('N', i), i, 20000, 'v', IF(i % 3 = 0, 'PAID', 'UNPAID'), "
                    + "CONCAT(IF(i <= 2000, 'T001', 'T002'), ':DIAGNOSIS:', i), 0, 0, 1, NOW(6) FROM n");
            statement.execute("INSERT INTO parking_exemption_pass (intt_cd, certificate_id, certificate_number, patient_no, vehicle_no_masked, "
                    + "exempt_minutes, pass_date, valid_until, zone_id, policy_version, status, settlement_status, version, source_once_key, "
                    + "issued_by, issued_at) WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 3000) "
                    + "SELECT IF(i <= 2000, 'T001', 'T002'), i, CONCAT('N', i), i, 'x', 60, DATE_ADD('2026-01-01', INTERVAL i % 300 DAY), "
                    + "NOW(6), 'Z', 'v', IF(i % 2 = 0, 'ISSUED', 'USED'), 'NONE', 0, CONCAT('src-', i), 1, NOW(6) FROM n");
        }
    }

    private static void cleanSeed(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM certificate_fee WHERE intt_cd IN ('T001', 'T002')");
            statement.execute("DELETE FROM parking_exemption_pass WHERE intt_cd IN ('T001', 'T002')");
        }
    }

    @Test
    @DisplayName("엔티티로 만든 표에서도 쓰기 잠금 조회가 표 전체를 잠그지 않는다")
    void lockScopeOnHibernateCreatedTablesStaysFarBelowTableSize() throws Exception {
        try (Connection connection = open()) {
            // given
            requireEntityCreatedTables(connection);
            seed(connection);
            try {
                // when
                long feeLocks = lockedRecords(connection, LATEST_FEE, "certificate_fee");
                long passLocks = lockedRecords(connection, PASS_BY_CERTIFICATE, "parking_exemption_pass");

                // then
                log.info("참고 엔티티 표 잠금 범위 전체 3000행 수수료 잠금 {} 면제권 잠금 {}", feeLocks, passLocks);
                assertThat(feeLocks).as("수수료 잠긴 레코드").isLessThan(100);
                assertThat(passLocks).as("면제권 잠긴 레코드").isLessThan(100);
            } finally {
                cleanSeed(connection);
            }
        }
    }

    private static List<String> precheckStatements() throws Exception {
        String text = Files.readString(PRECHECK).replaceAll("(?m)--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String part : text.split(";")) {
            if (!part.isBlank()) {
                statements.add(part.trim());
            }
        }
        return statements;
    }

    private static long indexFailureCount(Connection connection) throws Exception {
        for (String sql : precheckStatements()) {
            if (sql.contains("index_check_failure_count")) {
                try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        }
        throw new IllegalStateException("P60 에 색인 점검 문장이 없다");
    }

    private static List<String> indexFailureNames(Connection connection) throws Exception {
        List<String> names = new ArrayList<>();
        for (String sql : precheckStatements()) {
            if (sql.contains("index_check_failed_name")) {
                try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
                    while (rs.next()) {
                        names.add(rs.getString("index_check_failed_name"));
                    }
                }
            }
        }
        return names;
    }

    @Test
    @DisplayName("P60 은 색인이 모두 있으면 0 을 내고 색인이 빠지면 빠진 색인 이름을 알려 준다")
    void precheckDetectsMissingIndex() throws Exception {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            // given
            requireEntityCreatedTables(connection);
            long beforeDrop = indexFailureCount(connection);
            statement.execute("ALTER TABLE certificate_fee DROP INDEX idx_certificate_fee_refund");
            try {
                // when
                long afterDrop = indexFailureCount(connection);
                List<String> names = indexFailureNames(connection);

                // then
                assertThat(beforeDrop).isZero();
                assertThat(afterDrop).isEqualTo(1);
                assertThat(names).containsExactly("idx_certificate_fee_refund");
            } finally {
                statement.execute("CREATE INDEX idx_certificate_fee_refund ON certificate_fee (intt_cd, status, refund_required)");
            }
            assertThat(indexFailureCount(connection)).isZero();
        }
    }

    @Test
    @DisplayName("P60 은 색인 컬럼 순서가 다르면 빠진 것으로 알려 준다")
    void precheckDetectsDifferentColumnOrder() throws Exception {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            // given
            statement.execute("ALTER TABLE certificate_fee DROP INDEX idx_certificate_fee_patient");
            statement.execute("CREATE INDEX idx_certificate_fee_patient ON certificate_fee (patient_no, intt_cd)");
            try {
                // when
                List<String> names = indexFailureNames(connection);

                // then
                assertThat(names).containsExactly("idx_certificate_fee_patient");
            } finally {
                statement.execute("ALTER TABLE certificate_fee DROP INDEX idx_certificate_fee_patient");
                statement.execute("CREATE INDEX idx_certificate_fee_patient ON certificate_fee (intt_cd, patient_no)");
            }
            assertThat(indexFailureCount(connection)).isZero();
        }
    }
}
