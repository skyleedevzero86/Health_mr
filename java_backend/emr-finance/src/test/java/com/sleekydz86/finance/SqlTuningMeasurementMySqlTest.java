package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.EnabledWhenContainersAllowed;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@Tag("performance")
@EnabledWhenContainersAllowed
@Testcontainers(disabledWithoutDocker = true)
class SqlTuningMeasurementMySqlTest {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SqlTuningMeasurementMySqlTest.class);

    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");
    private static final List<String> INDEX_MIGRATIONS = List.of(
            "V11__Add_payment_lookup_indexes.sql",
            "V12__Add_prescription_date_index.sql",
            "V13__Add_audit_log_entity_index.sql",
            "V14__Add_check_in_status_date_index.sql",
            "V15__Add_treatment_status_date_index.sql");
    private static final int RUNS = 7;
    private static final String ANOMALY = java.util.Optional.ofNullable(System.getenv("SQLTUNE_ANOMALY")).orElse("rare");
    private static final String PAYMENT_DAY_BEFORE = "SELECT payment_id FROM payment "
            + "WHERE CAST(payment_date AS DATE) = DATE_SUB(CURDATE(), INTERVAL 30 DAY)";
    private static final String PAYMENT_DAY_AFTER = "SELECT payment_id FROM payment "
            + "WHERE payment_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) "
            + "AND payment_date < DATE_SUB(CURDATE(), INTERVAL 29 DAY)";
    private static final String PRESCRIPTION_DAY_BEFORE = "SELECT prescription_id FROM prescription "
            + "WHERE DATE(prescription_date) = DATE_SUB(CURDATE(), INTERVAL 30 DAY)";
    private static final String PRESCRIPTION_DAY_AFTER = "SELECT prescription_id FROM prescription "
            + "WHERE prescription_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) "
            + "AND prescription_date < DATE_SUB(CURDATE(), INTERVAL 29 DAY)";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("health_mr_sql_tuning")
            .withUsername("test")
            .withPassword("test")
            .withCommand("--innodb-buffer-pool-size=536870912", "--max-allowed-packet=67108864");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @MockitoBean
    private TreatmentCompletedEventListener treatmentCompletedEventListener;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PrescriptionRepository prescriptionRepository;

    private record Row(String scenario, String phase, String access, String key, String estimatedRows,
            double medianMillis, int returnedRows) {
    }

    @Test
    @DisplayName("색인과 쿼리 수정 전후의 실행 계획과 시간을 같은 데이터로 비교한다")
    void measureBeforeAndAfter() throws Exception {
        // given
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ANALYZE TABLE payment");
        loadData();
        for (String table : List.of("payment", "prescription", "audit_log", "check_in", "treatments")) {
            jdbc.execute("ANALYZE TABLE " + table);
        }
        Map<String, Long> counts = tableCounts(jdbc);
        List<Row> rows = new ArrayList<>();
        Map<String, String> beforeSql = scenarioBeforeSql();
        Map<String, String> afterSql = scenarioAfterSql();

        // when
        for (Map.Entry<String, String> entry : beforeSql.entrySet()) {
            rows.add(measure(jdbc, entry.getKey(), "전", entry.getValue()));
        }
        Set<Long> paymentBefore = idSet(jdbc, PAYMENT_DAY_BEFORE);
        Set<Long> prescriptionBefore = idSet(jdbc, PRESCRIPTION_DAY_BEFORE);
        for (String file : INDEX_MIGRATIONS) {
            runScript(Files.readString(MIGRATIONS.resolve(file), StandardCharsets.UTF_8));
        }
        Map<String, Integer> indexCountAfterFirst = indexCounts(jdbc);
        for (String file : INDEX_MIGRATIONS) {
            runScript(Files.readString(MIGRATIONS.resolve(file), StandardCharsets.UTF_8));
        }
        Map<String, Integer> indexCountAfterSecond = indexCounts(jdbc);
        for (String table : List.of("payment", "prescription", "audit_log", "check_in", "treatments")) {
            jdbc.execute("ANALYZE TABLE " + table);
        }
        for (String scenario : List.of("수납 하루치 조회", "처방 하루치 조회")) {
            rows.add(measure(jdbc, scenario, "후 쿼리 그대로", beforeSql.get(scenario)));
        }
        for (Map.Entry<String, String> entry : afterSql.entrySet()) {
            rows.add(measure(jdbc, entry.getKey(), "후", entry.getValue()));
        }
        Set<Long> paymentAfter = idSet(jdbc, PAYMENT_DAY_AFTER);
        Set<Long> prescriptionAfter = idSet(jdbc, PRESCRIPTION_DAY_AFTER);
        writeReport(counts, rows, indexCountAfterFirst);
        assertRepositoryKeepsDaySemantics(jdbc);

        // then
        assertThat(paymentAfter).isNotEmpty().isEqualTo(paymentBefore);
        assertThat(prescriptionAfter).isNotEmpty().isEqualTo(prescriptionBefore);
        assertThat(indexCountAfterSecond).isEqualTo(indexCountAfterFirst);
        assertThat(find(rows, "수납 하루치 조회", "전").access()).isEqualTo("ALL");
        assertThat(find(rows, "수납 하루치 조회", "후 쿼리 그대로").access()).isEqualTo("index");
        assertThat(find(rows, "수납 하루치 조회", "후").access()).as("성능 기준. 읽는 범위").isEqualTo("range");
        assertThat(find(rows, "처방 하루치 조회", "후 쿼리 그대로").access()).isEqualTo("index");
        assertThat(find(rows, "처방 하루치 조회", "후").access()).as("성능 기준. 읽는 범위").isEqualTo("range");
        assertThat(find(rows, "조회 기록 대상별 최근 20건", "후").key()).as("성능 기준. 사용한 색인").isEqualTo("idx_audit_log_entity_created");
        assertThat(find(rows, "수납 하루치 조회", "후").key()).as("성능 기준. 사용한 색인").isEqualTo("idx_payment_payment_date");
        assertThat(find(rows, "처방 하루치 조회", "후").key()).as("성능 기준. 사용한 색인").isEqualTo("idx_prescription_prescription_date");
        assertThat(find(rows, "수납 하루치 조회", "후").medianMillis()).as("성능 기준. 중앙값")
                .isLessThan(find(rows, "수납 하루치 조회", "전").medianMillis());
        assertThat(find(rows, "처방 하루치 조회", "후").medianMillis()).as("성능 기준. 중앙값")
                .isLessThan(find(rows, "처방 하루치 조회", "전").medianMillis());
    }

    private void assertRepositoryKeepsDaySemantics(JdbcTemplate jdbc) {
        jdbc.update("UPDATE payment SET payment_date = '1999-12-31 23:59:59.999999' WHERE payment_id = 1");
        jdbc.update("UPDATE payment SET payment_date = '2000-01-01 00:00:00' WHERE payment_id = 2");
        jdbc.update("UPDATE payment SET payment_date = '2000-01-01 23:59:59.999999' WHERE payment_id = 3");
        jdbc.update("UPDATE payment SET payment_date = '2000-01-02 00:00:00' WHERE payment_id = 4");
        jdbc.update("UPDATE prescription SET prescription_date = '1999-12-31 23:59:59.999999' WHERE prescription_id = 1");
        jdbc.update("UPDATE prescription SET prescription_date = '2000-01-01 00:00:00' WHERE prescription_id = 2");
        jdbc.update("UPDATE prescription SET prescription_date = '2000-01-01 23:59:59.999999' WHERE prescription_id = 3");
        jdbc.update("UPDATE prescription SET prescription_date = '2000-01-02 00:00:00' WHERE prescription_id = 4");
        LocalDate boundary = LocalDate.of(2000, 1, 1);
        Set<Long> payments = paymentRepository.findByPaymentDate(boundary).stream()
                .map(PaymentEntity::getPaymentId).collect(Collectors.toSet());
        Set<Long> prescriptions = prescriptionRepository.findTodayPrescriptions(boundary).stream()
                .map(PrescriptionEntity::getPrescriptionId).collect(Collectors.toSet());
        assertThat(payments).containsExactlyInAnyOrder(2L, 3L);
        assertThat(prescriptions).containsExactlyInAnyOrder(2L, 3L);
        assertThat(idSet(jdbc, "SELECT payment_id FROM payment WHERE CAST(payment_date AS DATE) = '2000-01-01'"))
                .isEqualTo(payments);
        assertThat(idSet(jdbc, "SELECT prescription_id FROM prescription "
                + "WHERE DATE(prescription_date) = '2000-01-01'")).isEqualTo(prescriptions);
        LocalDate today = LocalDate.now();
        jdbc.update("UPDATE payment SET payment_date = ? WHERE payment_id = 5", today.atTime(10, 0));
        Set<Long> todayPayments = paymentRepository.findTodayPayments().stream()
                .map(PaymentEntity::getPaymentId).collect(Collectors.toSet());
        assertThat(todayPayments).contains(5L);
        assertThat(idSet(jdbc, "SELECT payment_id FROM payment WHERE CAST(payment_date AS DATE) = '" + today + "'"))
                .isEqualTo(todayPayments);
    }

    private static Row find(List<Row> rows, String scenario, String phase) {
        return rows.stream().filter(r -> r.scenario().equals(scenario) && r.phase().equals(phase)).findFirst()
                .orElseThrow(() -> new AssertionError(scenario + " " + phase + " 측정이 없습니다"));
    }

    private static Map<String, String> scenarioBeforeSql() {
        Map<String, String> map = new java.util.LinkedHashMap<>();
        map.put("수납 하루치 조회", PAYMENT_DAY_BEFORE);
        map.put("수납 일주일 범위 조회", "SELECT payment_id FROM payment WHERE payment_date >= DATE_SUB(CURDATE(), "
                + "INTERVAL 60 DAY) AND payment_date < DATE_SUB(CURDATE(), INTERVAL 53 DAY)");
        map.put("미납 30일 초과 점검", "SELECT payment_id FROM payment WHERE payment_status IN ('UNPAID', 'PARTIAL') "
                + "AND payment_date < NOW() - INTERVAL 30 DAY ORDER BY payment_id LIMIT 500");
        map.put("미납 건수 세기", "SELECT COUNT(*) FROM payment WHERE payment_status = 'UNPAID' "
                + "AND payment_date < NOW() - INTERVAL 30 DAY");
        map.put("처방 하루치 조회", PRESCRIPTION_DAY_BEFORE);
        map.put("조회 기록 대상별 최근 20건", "SELECT id FROM audit_log WHERE entity_type = 'PATIENT' "
                + "AND entity_id = '777' ORDER BY created_at DESC LIMIT 20");
        map.put("조회 기록 대상별 건수", "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'PATIENT' "
                + "AND entity_id = '777'");
        map.put("접수 오래 대기 점검", "SELECT check_in_id FROM check_in WHERE check_in_status = 'PENDING' "
                + "AND check_in_date < NOW() - INTERVAL 1 DAY ORDER BY check_in_id LIMIT 500");
        map.put("진료 오래 진행 점검", "SELECT treatment_id FROM treatments WHERE treatment_status = 'IN_PROGRESS' "
                + "AND treatment_date < NOW() - INTERVAL 1 DAY ORDER BY treatment_id LIMIT 500");
        return map;
    }

    private static Map<String, String> scenarioAfterSql() {
        Map<String, String> map = new java.util.LinkedHashMap<>(scenarioBeforeSql());
        map.put("수납 하루치 조회", PAYMENT_DAY_AFTER);
        map.put("처방 하루치 조회", PRESCRIPTION_DAY_AFTER);
        return map;
    }

    private Row measure(JdbcTemplate jdbc, String scenario, String phase, String sql) {
        jdbc.queryForList(sql);
        double[] times = new double[RUNS];
        int returned = 0;
        for (int i = 0; i < RUNS; i++) {
            long start = System.nanoTime();
            returned = jdbc.queryForList(sql).size();
            times[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(times);
        List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN " + sql);
        Map<String, Object> first = plan.get(0);
        return new Row(scenario, phase, String.valueOf(first.get("type")), String.valueOf(first.get("key")),
                String.valueOf(first.get("rows")), times[RUNS / 2], returned);
    }

    private Set<Long> idSet(JdbcTemplate jdbc, String sql) {
        return jdbc.queryForList(sql, Long.class).stream().collect(Collectors.toCollection(HashSet::new));
    }

    private Map<String, Long> tableCounts(JdbcTemplate jdbc) {
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        for (String table : List.of("payment", "prescription", "audit_log", "check_in", "treatments")) {
            counts.put(table, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class));
        }
        return counts;
    }

    private Map<String, Integer> indexCounts(JdbcTemplate jdbc) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (String table : List.of("payment", "prescription", "audit_log", "check_in", "treatments")) {
            counts.put(table, jdbc.queryForObject("SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = ?", Integer.class, table));
        }
        return counts;
    }

    private void writeReport(Map<String, Long> counts, List<Row> rows, Map<String, Integer> indexCounts)
            throws IOException {
        StringBuilder out = new StringBuilder();
        out.append("이상 건 비율: ").append(ANOMALY).append('\n');
        out.append("행 수: ").append(counts).append('\n');
        out.append("색인 수 적용 후: ").append(indexCounts).append('\n').append('\n');
        out.append("| 상황 | 단계 | 접근 방식 | 사용한 색인 | 예상 읽는 행 | 중앙값 ms | 결과 행 |\n");
        out.append("|---|---|---|---|---:|---:|---:|\n");
        for (Row r : rows) {
            out.append(String.format("| %s | %s | %s | %s | %s | %.2f | %d |%n", r.scenario(), r.phase(), r.access(),
                    r.key(), r.estimatedRows(), r.medianMillis(), r.returnedRows()));
        }
        Path file = Path.of("build", "sql-tuning-report.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        log.info("표 인덱스 조정 측정 보고서\n{}", out);
    }

    private void loadData() throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS = 0");
            st.execute("SET SESSION cte_max_recursion_depth = 1000000");
            load(connection, "payment", 500_000, Map.of(
                    "patient_no", "1 + MOD(n * 7919, 20000)",
                    "payment_status", paymentStatusExpression(),
                    "payment_date", randomPast(730)));
            load(connection, "prescription", 300_000, Map.of("prescription_date", randomPast(730)));
            load(connection, "audit_log", 500_000, Map.of(
                    "user_id", "1 + MOD(n, 50)",
                    "action_type", "'READ'",
                    "entity_type", "CASE WHEN MOD(n, 100) < 80 THEN 'PATIENT' ELSE 'PAYMENT' END",
                    "entity_id", "CAST(1 + MOD(n, 20000) AS CHAR)",
                    "created_at", randomPast(365)));
            load(connection, "check_in", 300_000, Map.of(
                    "check_in_status", checkInStatusExpression(),
                    "check_in_date", randomPast(730)));
            load(connection, "treatments", 300_000, Map.of(
                    "treatment_status", treatmentStatusExpression(),
                    "treatment_date", randomPast(730)));
            st.execute("SET FOREIGN_KEY_CHECKS = 1");
        }
    }

    private static boolean common() {
        return "common".equals(ANOMALY);
    }

    private static String paymentStatusExpression() {
        if (common()) {
            return "CASE WHEN MOD(n, 100) < 90 THEN 'PAID' WHEN MOD(n, 100) < 95 THEN 'UNPAID' "
                    + "WHEN MOD(n, 100) < 97 THEN 'PARTIAL' WHEN MOD(n, 100) < 99 THEN 'CANCELLED' "
                    + "ELSE 'REFUNDED' END";
        }
        return "CASE WHEN MOD(n, 1000) = 0 THEN 'UNPAID' WHEN MOD(n, 1000) = 1 THEN 'PARTIAL' "
                + "WHEN MOD(n, 1000) < 5 THEN 'CANCELLED' WHEN MOD(n, 1000) < 7 THEN 'REFUNDED' ELSE 'PAID' END";
    }

    private static String checkInStatusExpression() {
        if (common()) {
            return "CASE WHEN MOD(n, 100) < 2 THEN 'PENDING' WHEN MOD(n, 100) < 97 THEN 'COMPLETED' "
                    + "ELSE 'CANCELLED' END";
        }
        return "CASE WHEN MOD(n, 2000) = 0 THEN 'PENDING' WHEN MOD(n, 100) < 97 THEN 'COMPLETED' "
                + "ELSE 'CANCELLED' END";
    }

    private static String treatmentStatusExpression() {
        if (common()) {
            return "CASE WHEN MOD(n, 100) < 2 THEN 'IN_PROGRESS' WHEN MOD(n, 100) < 4 THEN 'PENDING' "
                    + "WHEN MOD(n, 100) < 5 THEN 'CANCELLED' ELSE 'COMPLETED' END";
        }
        return "CASE WHEN MOD(n, 2000) = 0 THEN 'IN_PROGRESS' WHEN MOD(n, 100) < 4 THEN 'PENDING' "
                + "WHEN MOD(n, 100) < 5 THEN 'CANCELLED' ELSE 'COMPLETED' END";
    }

    private static String randomPast(int days) {
        return "NOW() - INTERVAL FLOOR(RAND(n) * " + days + " * 86400) SECOND";
    }

    private void load(Connection connection, String table, int total, Map<String, String> overrides)
            throws SQLException {
        List<String> columns = new ArrayList<>();
        List<String> expressions = new ArrayList<>();
        try (Statement st = connection.createStatement();
                var rs = st.executeQuery("SELECT column_name, data_type, column_type, is_nullable, column_default, "
                        + "extra, column_key FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = '" + table + "' ORDER BY ordinal_position")) {
            while (rs.next()) {
                String name = rs.getString("column_name");
                String dataType = rs.getString("data_type");
                String columnType = rs.getString("column_type");
                boolean nullable = "YES".equals(rs.getString("is_nullable"));
                String extra = rs.getString("extra") == null ? "" : rs.getString("extra");
                boolean generated = extra.contains("auto_increment") || extra.contains("GENERATED");
                String expression = overrides.get(name);
                if (generated && expression == null) {
                    continue;
                }
                if (expression == null) {
                    if (nullable || rs.getString("column_default") != null) {
                        continue;
                    }
                    expression = defaultExpression(name, dataType, columnType);
                }
                columns.add("`" + name + "`");
                expressions.add(expression);
            }
        }
        int batch = 100_000;
        try (Statement st = connection.createStatement()) {
            for (int from = 1; from <= total; from += batch) {
                int to = Math.min(from + batch - 1, total);
                st.execute("INSERT INTO `" + table + "` (" + String.join(", ", columns) + ") "
                        + "WITH RECURSIVE seq(n) AS (SELECT " + from + " UNION ALL SELECT n + 1 FROM seq WHERE n < "
                        + to + ") SELECT " + String.join(", ", expressions) + " FROM seq");
            }
        }
    }

    private static String defaultExpression(String name, String dataType, String columnType) {
        if (columnType.startsWith("enum(")) {
            String firstValue = columnType.substring(5, columnType.indexOf(')')).split(",")[0];
            return firstValue;
        }
        return switch (dataType) {
            case "bigint", "int", "smallint", "tinyint", "mediumint" ->
                    (name.endsWith("_id") || name.endsWith("_no")) ? "n" : "1";
            case "decimal", "double", "float" -> "0";
            case "datetime", "timestamp" -> "NOW()";
            case "date" -> "CURDATE()";
            case "bit" -> "b'0'";
            default -> "'x'";
        };
    }

    private void runScript(String script) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            StringBuilder statement = new StringBuilder();
            for (String line : script.split("\\R")) {
                if (line.trim().startsWith("--")) {
                    continue;
                }
                statement.append(line).append('\n');
                if (line.trim().endsWith(";")) {
                    st.execute(statement.toString().trim().replaceAll(";$", ""));
                    statement.setLength(0);
                }
            }
        }
    }
}
