package com.sleekydz86.finance;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
@DisplayName("하루치 조회의 날짜 경계와 색인 스크립트 재실행")
class DailyLookupBoundaryMySqlTest {

    private static final List<String> INDEX_MIGRATIONS = List.of(
            "add_payment_lookup_indexes",
            "add_prescription_date_index",
            "add_audit_log_entity_index",
            "add_check_in_status_date_index",
            "add_treatment_status_date_index");
    private static final List<String> BOUNDARIES = List.of("'1999-12-31 23:59:59.999999'", "'2000-01-01 00:00:00'",
            "'2000-01-01 23:59:59.999999'", "'2000-01-02 00:00:00'");

    private static long sequence = 700000L;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PrescriptionRepository prescriptionRepository;

    @Test
    @DisplayName("수납과 처방의 하루치 조회는 그날 0시부터 다음 날 0시 직전까지만 찾는다")
    void dayLookupKeepsBoundary() throws SQLException {
        // given
        List<Long> payments = insertDates("payment", "payment_id", "payment_date", BOUNDARIES);
        List<Long> prescriptions = insertDates("prescription", "prescription_id", "prescription_date", BOUNDARIES);
        LocalDate day = LocalDate.of(2000, 1, 1);

        // when
        List<Long> foundPayments = paymentRepository.findByPaymentDate(day).stream()
                .map(PaymentEntity::getPaymentId).collect(Collectors.toList());
        List<Long> foundPrescriptions = prescriptionRepository.findTodayPrescriptions(day).stream()
                .map(PrescriptionEntity::getPrescriptionId).collect(Collectors.toList());

        // then
        assertThat(foundPayments).containsExactlyInAnyOrderElementsOf(payments.subList(1, 3));
        assertThat(foundPrescriptions).containsExactlyInAnyOrderElementsOf(prescriptions.subList(1, 3));
    }

    @Test
    @DisplayName("기간 조회의 하루 끝은 마지막 1초를 빠뜨리지 않고 다음 날 0시도 섞지 않는다")
    void dayEndKeepsLastSecondOnly() throws SQLException {
        // given
        List<Long> payments = insertDates("payment", "payment_id", "payment_date", BOUNDARIES.stream()
                .map(date -> date.replace("2000-", "2001-").replace("1999-", "2000-")).toList());
        LocalDate day = LocalDate.of(2001, 1, 1);
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            st.executeUpdate("UPDATE payment SET intt_cd = 'DAYEND' WHERE payment_id IN ("
                    + payments.stream().map(String::valueOf).collect(Collectors.joining(",")) + ")");
        }

        // when
        List<Long> wholeDay = idsUntil(day, DayEnd.of(day));
        List<Long> untilSecond = idsUntil(day, day.atTime(23, 59, 59));
        List<Long> untilMax = idsUntil(day, day.atTime(java.time.LocalTime.MAX));

        // then
        assertThat(wholeDay).containsExactlyInAnyOrderElementsOf(payments.subList(1, 3));
        assertThat(untilSecond).as("옛 방식은 마지막 1초를 빠뜨림").containsExactly(payments.get(1));
        assertThat(untilMax).as("나노초 끝은 반올림되어 다음 날 0시를 섞음").containsExactlyInAnyOrderElementsOf(payments.subList(1, 4));
    }

    private List<Long> idsUntil(LocalDate day, java.time.LocalDateTime end) {
        return paymentRepository.findByPeriodAndInttCd(day.atStartOfDay(), end, "DAYEND").stream()
                .map(PaymentEntity::getPaymentId).collect(Collectors.toList());
    }

    @Test
    @DisplayName("오늘 수납 조회는 오늘 것만 찾는다")
    void todayLookupFindsToday() throws SQLException {
        // given
        LocalDate today = LocalDate.now();
        List<Long> payments = insertDates("payment", "payment_id", "payment_date",
                List.of("'" + today + " 10:00:00'", "'" + today.minusDays(1) + " 23:59:59.999999'",
                        "'" + today.plusDays(1) + " 00:00:00'"));

        // when
        List<Long> found = paymentRepository.findTodayPayments().stream()
                .map(PaymentEntity::getPaymentId).collect(Collectors.toList());

        // then
        assertThat(found).contains(payments.get(0)).doesNotContain(payments.get(1), payments.get(2));
    }

    @Test
    @DisplayName("색인 스크립트를 두 번 실행해도 오류가 없고 색인이 늘지 않는다")
    void indexScriptsRunTwice() throws Exception {
        // given
        runIndexScripts();
        List<String> first = indexes();

        // when
        runIndexScripts();

        // then
        assertThat(first).contains("payment.idx_payment_payment_date", "prescription.idx_prescription_prescription_date",
                "audit_log.idx_audit_log_entity_created");
        assertThat(indexes()).isEqualTo(first);
    }

    private List<Long> insertDates(String table, String idColumn, String dateColumn, List<String> dates)
            throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            List<String> columns = new ArrayList<>(List.of("`" + dateColumn + "`"));
            List<String[]> required = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SELECT column_name, data_type, column_type FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = '" + table + "' AND is_nullable = 'NO' "
                    + "AND column_default IS NULL AND extra = '' AND column_name <> '" + dateColumn + "'")) {
                while (rs.next()) {
                    columns.add("`" + rs.getString(1) + "`");
                    required.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3)});
                }
            }
            st.execute("SET FOREIGN_KEY_CHECKS = 0");
            try {
                for (String date : dates) {
                    List<String> row = new ArrayList<>(List.of(date));
                    sequence++;
                    for (String[] column : required) {
                        row.add(sampleValue(column[0], column[1], column[2]));
                    }
                    st.executeUpdate("INSERT INTO `" + table + "` (" + String.join(", ", columns) + ") VALUES ("
                            + String.join(", ", row) + ")", Statement.RETURN_GENERATED_KEYS);
                    try (ResultSet key = st.getGeneratedKeys()) {
                        assertThat(key.next()).as(table + " " + idColumn).isTrue();
                        ids.add(key.getLong(1));
                    }
                }
            } finally {
                st.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
        }
        return ids;
    }

    private static String sampleValue(String name, String dataType, String columnType) {
        if (columnType.startsWith("enum(")) {
            return columnType.substring(5, columnType.indexOf(')')).split(",")[0];
        }
        if (dataType.equals("bigint") && (name.endsWith("_id") || name.endsWith("_no"))) {
            return String.valueOf(sequence);
        }
        return switch (dataType) {
            case "bigint", "int", "smallint", "tinyint", "mediumint", "decimal", "double", "float" -> "1";
            case "datetime", "timestamp" -> "NOW()";
            case "date" -> "CURDATE()";
            case "bit" -> "b'0'";
            default -> "'x'";
        };
    }

    private List<String> indexes() throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery("SELECT DISTINCT table_name, index_name FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name IN ('payment', 'prescription', 'audit_log', "
                        + "'check_in', 'treatments') ORDER BY table_name, index_name")) {
            while (rs.next()) {
                names.add(rs.getString(1) + "." + rs.getString(2));
            }
        }
        return names;
    }

    private void runIndexScripts() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            for (String file : INDEX_MIGRATIONS) {
                StringBuilder statement = new StringBuilder();
                for (String line : Files.readAllLines(MigrationSql.upgrade(file))) {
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
}
