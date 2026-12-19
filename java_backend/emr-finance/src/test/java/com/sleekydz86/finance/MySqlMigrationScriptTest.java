package com.sleekydz86.finance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class MySqlMigrationScriptTest {

    private static final Path SCRIPT = Path.of("..", "db", "mysql", "migration", "V2__Add_audit_log_reason_column.sql");
    private static final Path DOCUMENT_SCRIPT = Path.of("..", "db", "mysql", "migration", "V3__Create_document_tables.sql");
    private static final Path ROLE_SCRIPT = Path.of("..", "db", "mysql", "migration", "V1__Expand_role_columns.sql");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("emr_migration_test")
            .withUsername("test")
            .withPassword("test");

    @Test
    @DisplayName("V2 스크립트가 reason 칸을 만들고 두 번 실행해도 오류가 없다")
    void addsReasonColumnAndIsRepeatable() throws Exception {
        // given
        FileSystemResource script = new FileSystemResource(SCRIPT);
        assertThat(Files.exists(SCRIPT)).isTrue();
        try (Connection connection = DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, outcome VARCHAR(20))");
            statement.execute("INSERT INTO audit_log (id, outcome) VALUES (1, 'SUCCESS')");

            // when
            ScriptUtils.executeSqlScript(connection, script);
            ScriptUtils.executeSqlScript(connection, script);

            // then
            try (ResultSet columns = statement.executeQuery(
                    "SELECT data_type, character_maximum_length, is_nullable FROM information_schema.columns "
                            + "WHERE table_schema = DATABASE() AND table_name = 'audit_log' AND column_name = 'reason'")) {
                assertThat(columns.next()).isTrue();
                assertThat(columns.getString("data_type")).isEqualTo("varchar");
                assertThat(columns.getInt("character_maximum_length")).isEqualTo(200);
                assertThat(columns.getString("is_nullable")).isEqualTo("YES");
            }
            try (ResultSet rows = statement.executeQuery("SELECT reason FROM audit_log WHERE id = 1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("reason")).isNull();
            }
        }
    }

    @Test
    @DisplayName("V1 스크립트가 role 칸을 VARCHAR 20으로 넓히고 새 역할 값을 넣을 수 있다")
    void expandsRoleColumns() throws Exception {
        // given
        FileSystemResource script = new FileSystemResource(ROLE_SCRIPT);
        assertThat(Files.exists(ROLE_SCRIPT)).isTrue();
        try (Connection connection = DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE `user` (id BIGINT PRIMARY KEY, `role` ENUM('ADMIN','DOCTOR','NURSE','STAFF','WAIT') NOT NULL)");
            statement.execute("CREATE TABLE employment_history (id BIGINT PRIMARY KEY, `role` ENUM('ADMIN','DOCTOR','NURSE','STAFF','WAIT') NOT NULL)");

            // when
            ScriptUtils.executeSqlScript(connection, script);
            statement.execute("INSERT INTO `user` (id, `role`) VALUES (1, 'MEDICAL_RECORDS')");
            statement.execute("INSERT INTO employment_history (id, `role`) VALUES (1, 'PHARMACIST')");

            // then
            try (ResultSet columns = statement.executeQuery(
                    "SELECT table_name, data_type, character_maximum_length FROM information_schema.columns "
                            + "WHERE table_schema = DATABASE() AND column_name = 'role' "
                            + "AND table_name IN ('user', 'employment_history') ORDER BY table_name")) {
                int count = 0;
                while (columns.next()) {
                    assertThat(columns.getString("data_type")).isEqualTo("varchar");
                    assertThat(columns.getInt("character_maximum_length")).isEqualTo(20);
                    count++;
                }
                assertThat(count).isEqualTo(2);
            }
        }
    }

    @Test
    @DisplayName("V3 스크립트가 문서 표 두 개를 만들고 두 번 실행해도 오류가 없다")
    void createsDocumentTablesAndIsRepeatable() throws Exception {
        // given
        FileSystemResource script = new FileSystemResource(DOCUMENT_SCRIPT);
        assertThat(Files.exists(DOCUMENT_SCRIPT)).isTrue();
        try (Connection connection = DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {

            // when
            ScriptUtils.executeSqlScript(connection, script);
            ScriptUtils.executeSqlScript(connection, script);
            statement.execute("INSERT INTO medical_documents (patient_no, document_type, current_version, status, created_by, created_at) "
                    + "VALUES (100, 'SCAN', 1, 'ACTIVE', 5, NOW(6))");
            statement.execute("INSERT INTO document_versions (document_id, version_no, sha256, object_key, content_type, size_bytes, uploaded_by, uploaded_at) "
                    + "VALUES (1, 1, REPEAT('a', 64), 'key-1', 'application/pdf', 10, 5, NOW(6))");
            Throwable duplicate = org.assertj.core.api.Assertions.catchThrowable(() -> statement.execute(
                    "INSERT INTO document_versions (document_id, version_no, sha256, object_key, content_type, size_bytes, uploaded_by, uploaded_at) "
                            + "VALUES (1, 1, REPEAT('b', 64), 'key-2', 'application/pdf', 10, 5, NOW(6))"));

            // then
            try (ResultSet tables = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                            + "AND table_name IN ('medical_documents', 'document_versions')")) {
                assertThat(tables.next()).isTrue();
                assertThat(tables.getInt(1)).isEqualTo(2);
            }
            assertThat(duplicate).isNotNull();
        }
    }
}
