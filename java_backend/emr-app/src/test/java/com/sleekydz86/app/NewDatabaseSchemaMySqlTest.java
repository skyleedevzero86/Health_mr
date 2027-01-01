package com.sleekydz86.app;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.MySqlTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledOnMySqlTarget
class NewDatabaseSchemaMySqlTest {

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("new_database_schema")
            .withUsername("test")
            .withPassword("test");

    @BeforeEach
    void emptyDatabase() throws Exception {
        MYSQL.recreateDatabase();
    }

    @Test
    @DisplayName("빈 데이터베이스에 새 SQL 묶음만 실행하면 validate 설정으로 전체 앱이 기동하고 구조가 바뀌지 않는다")
    void appStartsOnNewDatabaseBundle() throws Exception {
        // given
        List<Path> bundle = MigrationSql.newDatabase();
        assertThat(bundle).extracting(path -> path.getFileName().toString()).containsExactly(
                "ms1__setting.sql", "ms2__create.sql", "ms3__column.sql", "ms4__comment.sql", "ms5__insert.sql", "ms6__select.sql",
                "ms7__index.sql");
        applyBundle();
        List<String> before = rows("SELECT CONCAT_WS('|', table_name, column_name, column_type, is_nullable) "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() ORDER BY table_name, column_name");

        // when
        boolean active;
        try (ConfigurableApplicationContext context = SchemaValidateStartupMySqlTest.start(MYSQL, "validate")) {
            active = context.isActive();
        }

        // then
        assertThat(active).isTrue();
        assertThat(rows("SELECT CONCAT_WS('|', table_name, column_name, column_type, is_nullable) "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() ORDER BY table_name, column_name")).isEqualTo(before);
        assertThat(rows("SELECT CONCAT(counter_name, '=', current_value) FROM patient_number_counter")).containsExactly("patient=0");
        assertThat(rows("SELECT table_name FROM information_schema.views WHERE table_schema = DATABASE() ORDER BY table_name"))
                .containsExactly("analytics_payment_daily", "analytics_treatment_daily");
    }

    @Test
    @DisplayName("새 SQL 묶음은 중복 금지와 외래 키와 값 검사를 빠짐없이 만들고 같은 열에 중복 금지를 두 번 걸지 않는다")
    void bundleKeepsConstraints() throws Exception {
        // given
        String uniqueColumns = "SELECT CONCAT(table_name, ':', GROUP_CONCAT(column_name ORDER BY seq_in_index)) AS unique_columns "
                + "FROM information_schema.statistics WHERE table_schema = DATABASE() AND non_unique = 0 AND index_name <> 'PRIMARY' "
                + "GROUP BY table_name, index_name";

        // when
        applyBundle();

        // then
        assertThat(rows(uniqueColumns)).hasSize(67).doesNotHaveDuplicates()
                .contains("patient:rrn_hmac", "board_like:board_id,user_id", "board_view:board_id,user_id", "disability:patient_no",
                        "equipment_integration:equipment_id", "holiday:holiday_date", "medical_fee:treatment_id,medical_type_id", "medical_license:license_kind,license_number", "medical_license:professional_id,license_kind", "payment:treatment_id", "professional_account:active_user", "signed_document:active_source", "staff_signature:active_owner", "treatments:check_in_id");
        assertThat(rows("SELECT constraint_name FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE()")).hasSize(98);
        assertThat(rows("SELECT constraint_name FROM information_schema.check_constraints WHERE constraint_schema = DATABASE()")).hasSize(14);
    }

    @Test
    @DisplayName("병원과 시각 색인은 새 묶음에 들어 있고 되돌리기와 올리기를 두 번씩 실행해도 나머지 색인이 그대로다")
    void institutionDateIndexesCanBeRolledBackAndAddedAgain() throws Exception {
        // given
        String added = "SELECT CONCAT(table_name, ':', index_name, ':', GROUP_CONCAT(column_name ORDER BY seq_in_index)) FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND index_name LIKE 'idx\\_%\\_institution\\_date' AND table_name IN ('treatments', 'reservation') "
                + "GROUP BY table_name, index_name ORDER BY table_name";
        String others = "SELECT CONCAT_WS(':', table_name, index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index)) FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND index_name NOT IN ('idx_treatments_institution_date', 'idx_reservation_institution_date') "
                + "GROUP BY table_name, index_name, non_unique ORDER BY table_name, index_name";
        String[] expected = {"reservation:idx_reservation_institution_date:intt_cd,reservation_datetime",
                "treatments:idx_treatments_institution_date:intt_cd,treatment_date"};
        Path up = MigrationSql.upgradeFiles().stream().filter(path -> path.endsWith("up7__index.sql")).findFirst().orElseThrow();
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down7__index.sql")).findFirst().orElseThrow();
        applyBundle();
        assertThat(rows(added)).containsExactly(expected);
        List<String> rest = rows(others);

        // when
        run(down, down);
        List<String> removed = rows(added);
        List<String> restAfterDown = rows(others);
        run(up, up);

        // then
        assertThat(removed).isEmpty();
        assertThat(restAfterDown).isEqualTo(rest);
        assertThat(rows(added)).containsExactly(expected);
        assertThat(rows(others)).isEqualTo(rest);
    }

    private static void run(Path... files) throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : files) {
                ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
            }
        }
    }

    private static void applyBundle() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : MigrationSql.newDatabase()) {
                if (hasStatement(file)) {
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
                }
            }
        }
    }

    private static boolean hasStatement(Path file) throws Exception {
        return java.nio.file.Files.readAllLines(file).stream().anyMatch(line -> !line.isBlank() && !line.startsWith("--"));
    }

    private static List<String> rows(String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = MYSQL.adminConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                rows.add(result.getString(1));
            }
        }
        return rows;
    }
}
