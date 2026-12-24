package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class PatientPassportMigrationMySqlTest {

    private static final String PASSPORT_LENGTH = "modify_patient_passport_column_length";
    private static final String PASSPORT_VERSION = "add_patient_passport_enc_version_column";
    private static final String KEY_CHECK = "create_encryption_key_check_table";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("passport_migration")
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

    private String queryString(Statement statement, String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            return rows.next() ? rows.getString(1) : null;
        }
    }

    @BeforeEach
    void oldPatientTable() throws Exception {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS patient");
            statement.execute("DROP TABLE IF EXISTS encryption_key_check");
            statement.execute("CREATE TABLE patient (patient_no BIGINT NOT NULL PRIMARY KEY, "
                    + "patient_passport VARCHAR(50) NULL, passport_hmac VARCHAR(64) NULL) DEFAULT CHARSET = utf8mb4");
            statement.execute("INSERT INTO patient (patient_no, patient_passport, passport_hmac) VALUES "
                    + "(1, 'M12345678', 'h1'), (2, NULL, NULL), (3, '" + "A".repeat(50) + "', 'h3')");
        }
    }

    @Test
    @DisplayName("여권 열 길이 SQL은 여권 열을 500자로 넓히고 기존 값과 행 수를 그대로 둔다")
    void widensColumnAndKeepsData() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {

            // when
            run(statement, PASSPORT_LENGTH);

            // then
            assertThat(queryLong(statement, "SELECT character_maximum_length FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'"))
                    .isEqualTo(500L);
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM patient")).isEqualTo(3L);
            assertThat(queryString(statement, "SELECT patient_passport FROM patient WHERE patient_no = 1")).isEqualTo("M12345678");
            assertThat(queryString(statement, "SELECT patient_passport FROM patient WHERE patient_no = 2")).isNull();
            assertThat(queryString(statement, "SELECT is_nullable FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'"))
                    .isEqualTo("YES");
        }
    }

    @Test
    @DisplayName("여권 열 길이 SQL을 다시 실행해도 아무것도 바뀌지 않고 240자 암호문이 들어간다")
    void isRerunnableAndHoldsMaximumCiphertext() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, PASSPORT_LENGTH);

            // when
            run(statement, PASSPORT_LENGTH);
            statement.execute("UPDATE patient SET patient_passport = '" + "B".repeat(240) + "' WHERE patient_no = 2");

            // then
            assertThat(queryLong(statement, "SELECT character_maximum_length FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'"))
                    .isEqualTo(500L);
            assertThat(queryLong(statement, "SELECT CHAR_LENGTH(patient_passport) FROM patient WHERE patient_no = 2"))
                    .isEqualTo(240L);
        }
    }

    @Test
    @DisplayName("여권 열이 없는 표에서 여권 열 길이 SQL은 조용히 넘어가지 않고 실패한다")
    void failsWhenColumnIsMissing() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE patient DROP COLUMN patient_passport");

            // when
            Throwable thrown = catchThrowable(() -> run(statement, PASSPORT_LENGTH));

            // then
            assertThat(thrown).isInstanceOf(SQLException.class).hasMessageContaining("patient_passport_column_missing");
        }
    }

    @Test
    @DisplayName("여권 버전 열 SQL은 버전 열을 비어 있는 값으로 추가하고 다시 실행해도 안전하다")
    void addsNullableVersionColumn() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {

            // when
            run(statement, PASSPORT_VERSION);
            run(statement, PASSPORT_VERSION);

            // then
            assertThat(queryString(statement, "SELECT column_type FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'passport_enc_version'"))
                    .isEqualTo("tinyint");
            assertThat(queryString(statement, "SELECT is_nullable FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'passport_enc_version'"))
                    .isEqualTo("YES");
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM patient WHERE passport_enc_version IS NULL")).isEqualTo(3L);
        }
    }

    @Test
    @DisplayName("키 확인 표 SQL은 키 확인 표를 만들고 다시 실행해도 기존 행을 건드리지 않는다")
    void createsTableAndKeepsRows() throws Exception {
        // given
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            run(statement, KEY_CHECK);
            statement.execute("INSERT INTO encryption_key_check (check_name, encrypted_label, label_hmac, created_at) "
                    + "VALUES ('default', 'enc', 'hmac', NOW(6))");

            // when
            run(statement, KEY_CHECK);

            // then
            assertThat(queryLong(statement, "SELECT COUNT(*) FROM encryption_key_check")).isEqualTo(1L);
            assertThat(queryString(statement, "SELECT encrypted_label FROM encryption_key_check WHERE check_name = 'default'"))
                    .isEqualTo("enc");
        }
    }
}
