package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class PatientNumberMigrationMySqlTest {

    private static final String NUMBER_COUNTER = "create_patient_number_counter_table";
    private static final String START_VALUE = "insert_patient_number_counter_start_value";
    private static final String RRN_UNIQUE = "add_patient_rrn_hmac_unique_index";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("patient_number")
            .withUsername("test")
            .withPassword("test");

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
    }

    private void run(Statement statement, String file) throws Exception {
        Path path = MigrationSql.upgrade(file);
        assertThat(Files.exists(path)).as(path.toString()).isTrue();
        StringBuilder body = new StringBuilder();
        for (String line : Files.readAllLines(path)) {
            if (!line.stripLeading().startsWith("--")) {
                body.append(line).append('\n');
            }
        }
        for (String sql : body.toString().split(";")) {
            if (!sql.isBlank()) {
                statement.execute(sql);
            }
        }
    }

    private long queryLong(Statement statement, String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    @BeforeEach
    void sourceTables() throws Exception {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            for (String table : new String[]{"patient_number_counter", "patient", "consent_instances",
                    "medical_documents", "audit_log"}) {
                statement.execute("DROP TABLE IF EXISTS " + table);
            }
            statement.execute("CREATE TABLE patient (patient_no BIGINT NOT NULL PRIMARY KEY, patient_rrn VARCHAR(500) NULL, rrn_hmac VARCHAR(64) NULL)");
            statement.execute("CREATE TABLE consent_instances (consent_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, patient_no BIGINT NOT NULL)");
            statement.execute("CREATE TABLE medical_documents (document_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, patient_no BIGINT NOT NULL)");
            statement.execute("CREATE TABLE audit_log (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, entity_type VARCHAR(100) NOT NULL, entity_id VARCHAR(100) NOT NULL)");
            statement.execute("INSERT INTO patient (patient_no, rrn_hmac) VALUES (1, 'a'), (5, 'b')");
            statement.execute("INSERT INTO consent_instances (patient_no) VALUES (7)");
            statement.execute("INSERT INTO medical_documents (patient_no) VALUES (3)");
            statement.execute("INSERT INTO audit_log (entity_type, entity_id) VALUES "
                    + "('Patient', '12'), ('Patient', 'search:name'), ('Patient', '123456789'), ('Consent', '999')");
        }
    }

    @Test
    @DisplayName("카운터 표 SQL이 만든 카운터 표의 열 종류가 엔티티와 같다")
    void counterTableMatchesEntity() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, NUMBER_COUNTER);
            run(statement, NUMBER_COUNTER);

            // when
            StringBuilder columns = new StringBuilder();
            try (ResultSet rows = statement.executeQuery("SELECT column_name, column_type, is_nullable "
                    + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                    + "AND table_name = 'patient_number_counter' ORDER BY ordinal_position")) {
                while (rows.next()) {
                    columns.append(rows.getString(1)).append(' ').append(rows.getString(2)).append(' ')
                            .append(rows.getString(3)).append(';');
                }
            }

            // then
            assertThat(columns.toString()).isEqualTo(
                    "counter_name varchar(40) NO;current_value bigint NO;updated_at datetime(6) NO;");
        }
    }

    @Test
    @DisplayName("시작값 SQL은 환자 동의서 문서 감사 기록의 번호 가운데 가장 큰 값으로 시작하고 다시 실행해도 같다")
    void startValueIsLargestNumberAcrossSources() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, NUMBER_COUNTER);

            // when
            run(statement, START_VALUE);
            long first = queryLong(statement, "SELECT current_value FROM patient_number_counter WHERE counter_name = 'patient'");
            run(statement, START_VALUE);
            long second = queryLong(statement, "SELECT current_value FROM patient_number_counter WHERE counter_name = 'patient'");

            // then
            assertThat(first).isEqualTo(12L);
            assertThat(second).isEqualTo(12L);
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM patient_number_counter")).isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("네 출처 가운데 어느 하나만 가장 커도 시작값 SQL은 그 값으로 시작하고 모두 비면 0이며 한도를 넘으면 한도로 맞춘다")
    void eachSourceCanSetStartValue() throws Exception {
        // given
        String[][] cases = {
                {"INSERT INTO patient (patient_no, rrn_hmac) VALUES (40, 'x')", "40"},
                {"INSERT INTO consent_instances (patient_no) VALUES (41)", "41"},
                {"INSERT INTO medical_documents (patient_no) VALUES (42)", "42"},
                {"INSERT INTO audit_log (entity_type, entity_id) VALUES ('Patient', '43')", "43"},
                {"SELECT 1", "0"},
                {"INSERT INTO patient (patient_no, rrn_hmac) VALUES (100000005, 'y')", "99999999"}
        };
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, NUMBER_COUNTER);
            for (String[] testCase : cases) {
                for (String table : new String[]{"patient_number_counter", "patient", "consent_instances",
                        "medical_documents", "audit_log"}) {
                    statement.execute("DELETE FROM " + table);
                }
                statement.execute(testCase[0]);

                // when
                run(statement, START_VALUE);

                // then
                assertThat(queryLong(statement, "SELECT current_value FROM patient_number_counter"))
                        .as(testCase[0]).isEqualTo(Long.parseLong(testCase[1]));
            }
        }
    }

    @Test
    @DisplayName("시작값 SQL을 다시 실행해도 이미 올라간 카운터를 내리지 않고 바꾼 시각도 그대로 둔다")
    void rerunNeverLowersCounter() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, NUMBER_COUNTER);
            run(statement, START_VALUE);
            statement.execute("UPDATE patient_number_counter SET current_value = 50, "
                    + "updated_at = '2026-01-01 00:00:00' WHERE counter_name = 'patient'");

            // when
            run(statement, START_VALUE);

            // then
            assertThat(queryLong(statement, "SELECT current_value FROM patient_number_counter")).isEqualTo(50L);
            try (ResultSet rows = statement.executeQuery("SELECT updated_at FROM patient_number_counter")) {
                rows.next();
                assertThat(rows.getTimestamp(1)).isEqualTo(Timestamp.valueOf("2026-01-01 00:00:00"));
            }
        }
    }

    @Test
    @DisplayName("카운터 표는 99999999를 넘는 값과 음수를 거부한다")
    void counterRangeIsChecked() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, NUMBER_COUNTER);
            run(statement, START_VALUE);

            // when
            Throwable over = catchThrowable(() -> statement.execute(
                    "UPDATE patient_number_counter SET current_value = 100000000"));
            Throwable negative = catchThrowable(() -> statement.execute(
                    "UPDATE patient_number_counter SET current_value = -1"));

            // then
            assertThat(over).isInstanceOf(SQLException.class);
            assertThat(negative).isInstanceOf(SQLException.class);
            assertThat(queryLong(statement, "SELECT current_value FROM patient_number_counter")).isEqualTo(12L);
        }
    }

    @Test
    @DisplayName("중복 금지 SQL을 두 번 실행해도 안전하고 같은 주민번호 해시는 거부하며 빈 해시는 여러 줄 허용한다")
    void uniqueIndexRejectsSameHash() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, RRN_UNIQUE);
            run(statement, RRN_UNIQUE);

            // when
            Throwable duplicate = catchThrowable(() -> statement.execute(
                    "INSERT INTO patient (patient_no, rrn_hmac) VALUES (9, 'a')"));
            statement.execute("INSERT INTO patient (patient_no, rrn_hmac) VALUES (10, NULL), (11, NULL)");

            // then
            assertThat(duplicate).isInstanceOf(SQLException.class).hasMessageContaining("uk_patient_rrn_hmac");
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac' AND non_unique = 0")).isEqualTo(1L);
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM patient WHERE rrn_hmac IS NULL")).isEqualTo(2L);
        }
    }

    @Test
    @DisplayName("이미 같은 주민번호 해시가 두 줄 있으면 중복 금지 SQL은 실패하고 인덱스를 만들지 않는다")
    void uniqueIndexFailsWhenDuplicatesExist() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO patient (patient_no, rrn_hmac) VALUES (20, 'a')");

            // when
            Throwable thrown = catchThrowable(() -> run(statement, RRN_UNIQUE));

            // then
            assertThat(thrown).isInstanceOf(SQLException.class);
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac'")).isZero();
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "CREATE INDEX uk_patient_rrn_hmac ON patient (rrn_hmac)",
            "CREATE UNIQUE INDEX uk_patient_rrn_hmac ON patient (patient_no)",
            "CREATE UNIQUE INDEX uk_patient_rrn_hmac ON patient (rrn_hmac, patient_no)",
            "CREATE UNIQUE INDEX uk_patient_rrn_hmac ON patient (rrn_hmac(10))"
    })
    @DisplayName("같은 이름이지만 유니크가 아니거나 열이나 순서나 길이가 다른 인덱스가 있으면 중복 금지 SQL은 넘어가지 않고 실패한다")
    void uniqueIndexFailsWhenSameNameHasWrongShape(String wrongIndex) throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute(wrongIndex);

            // when
            Throwable thrown = catchThrowable(() -> run(statement, RRN_UNIQUE));

            // then
            assertThat(thrown).isInstanceOf(SQLException.class).hasMessageContaining("uk_patient_rrn_hmac");
        }
    }

    @Test
    @DisplayName("올바른 모양의 인덱스가 이미 있으면 중복 금지 SQL은 그대로 넘어간다")
    void uniqueIndexWithRightShapeIsKept() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE UNIQUE INDEX uk_patient_rrn_hmac ON patient (rrn_hmac)");

            // when
            run(statement, RRN_UNIQUE);

            // then
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac' AND non_unique = 0 AND column_name = 'rrn_hmac'"))
                    .isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("주민번호는 있는데 해시가 빈 행이 있으면 중복 금지 SQL은 백필이 먼저라는 이름의 오류로 실패하고 인덱스를 만들지 않는다")
    void uniqueIndexFailsWhenRowsLackHash() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO patient (patient_no, patient_rrn, rrn_hmac) VALUES (30, 'cipher-text', NULL)");

            // when
            Throwable thrown = catchThrowable(() -> run(statement, RRN_UNIQUE));

            // then
            assertThat(thrown).isInstanceOf(SQLException.class)
                    .hasMessageContaining("rrn_hmac_backfill_required_before_unique_index");
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac'")).isZero();
        }
    }

    @Test
    @DisplayName("주민번호와 해시가 모두 빈 행은 백필 대상이 아니므로 중복 금지 SQL을 막지 않는다")
    void rowsWithoutRrnDoNotBlockUniqueIndex() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO patient (patient_no, patient_rrn, rrn_hmac) VALUES (31, NULL, NULL), (32, '', NULL)");

            // when
            run(statement, RRN_UNIQUE);

            // then
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac' AND non_unique = 0")).isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("맞는 모양의 인덱스가 이미 있으면 해시가 빈 줄이 있어도 중복 금지 SQL 재실행은 멈추지 않는다")
    void rerunWithExistingIndexIsNotBlockedByRowsLackingHash() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, RRN_UNIQUE);
            statement.execute("INSERT INTO patient (patient_no, patient_rrn, rrn_hmac) VALUES (33, 'cipher-text', NULL)");

            // when
            run(statement, RRN_UNIQUE);

            // then
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' "
                    + "AND index_name = 'uk_patient_rrn_hmac' AND non_unique = 0")).isEqualTo(1L);
        }
    }
}
