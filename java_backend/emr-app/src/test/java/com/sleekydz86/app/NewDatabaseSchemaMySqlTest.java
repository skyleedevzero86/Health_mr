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
import static org.assertj.core.api.Assertions.catchThrowable;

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
                "ms7__index.sql", "ms8__treatment.sql", "ms9__exchange.sql", "ms10__coverage.sql",
                "ms11__statistics.sql");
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
        assertThat(rows(uniqueColumns)).hasSize(68).doesNotHaveDuplicates()
                .contains("hl7_patient_change:message_id", "patient:rrn_hmac", "board_like:board_id,user_id", "board_view:board_id,user_id", "disability:patient_no",
                        "equipment_integration:equipment_id", "holiday:holiday_date", "medical_fee:treatment_id,medical_type_id", "medical_license:license_kind,license_number", "medical_license:professional_id,license_kind", "payment:treatment_id", "professional_account:active_user", "signed_document:active_source", "staff_signature:active_owner", "treatments:check_in_id");
        assertThat(rows("SELECT constraint_name FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE()")).hasSize(99);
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

    @Test
    @DisplayName("진료의 취소 사유와 고친 번호 칸은 되돌리고 다시 올려도 진료가 그대로고 남은 취소 사유는 승인 없이 지워지지 않는다")
    void treatmentColumnsCanBeRolledBackWithoutLosingReasons() throws Exception {
        // given
        String columns = "SELECT CONCAT_WS('|', table_name, ordinal_position, column_name, column_type, is_nullable, COALESCE(column_default, '없음'), "
                + "column_comment) FROM information_schema.columns WHERE table_schema = DATABASE() ORDER BY table_name, ordinal_position";
        String treatments = "SELECT CONCAT_WS('|', treatment_id, treatment_status, treatment_comment, treatment_date, treatment_doc) FROM treatments ORDER BY 1";
        Path up = MigrationSql.upgradeFiles().stream().filter(path -> path.endsWith("up8__treatment.sql")).findFirst().orElseThrow();
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down8__treatment.sql")).findFirst().orElseThrow();
        applyBundle();
        List<String> installed = rows(columns);
        execute("SET FOREIGN_KEY_CHECKS = 0", "INSERT INTO treatments (treatment_comment, treatment_date, treatment_status, treatment_type, treatment_doc, "
                + "cancel_reason, revision_no) VALUES ('적어 둔 소견', '2026-12-01 10:00:00', 'CANCELLED', 'OUTPATIENT', 1, '환자 요청', 3), "
                + "('경과 양호', '2026-12-02 10:00:00', 'COMPLETED', 'OUTPATIENT', 1, NULL, 2)");
        List<String> before = rows(treatments);

        // when
        Throwable refused = catchThrowable(() -> run(down));
        List<String> afterRefusal = rows(columns);
        List<String> reasons = rows("SELECT COALESCE(cancel_reason, '없음') FROM treatments ORDER BY treatment_id");
        execute("UPDATE treatments SET cancel_reason = NULL");
        run(down, down);
        List<String> removed = rows(columns);
        List<String> afterDown = rows(treatments);
        run(up, up);

        // then
        assertThat(refused).hasStackTraceContaining("stopped_because_cancel_reasons_remain");
        assertThat(afterRefusal).isEqualTo(installed);
        assertThat(reasons).containsExactly("환자 요청", "없음");
        assertThat(removed).hasSize(installed.size() - 2).noneMatch(column -> column.startsWith("treatments|") && column.contains("revision_no"));
        assertThat(rows(columns)).isEqualTo(installed);
        assertThat(List.of(afterDown, rows(treatments))).containsOnly(before);
        assertThat(rows("SELECT CONCAT(COALESCE(cancel_reason, '없음'), ':', revision_no) FROM treatments")).containsOnly("없음:0");
    }

    @Test
    @DisplayName("취소 사유를 백업하고 승인받았다고 표시한 접속에서는 되돌리기가 끝까지 실행된다")
    void approvedRollbackRemovesReasons() throws Exception {
        // given
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down8__treatment.sql")).findFirst().orElseThrow();
        applyBundle();
        execute("SET FOREIGN_KEY_CHECKS = 0", "INSERT INTO treatments (treatment_comment, treatment_date, treatment_status, treatment_type, treatment_doc, "
                + "cancel_reason) VALUES ('적어 둔 소견', '2026-12-01 10:00:00', 'CANCELLED', 'OUTPATIENT', 1, '환자 요청')");

        // when
        try (Connection connection = MYSQL.adminConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET @cancel_reason_saved := 1");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(down), StandardCharsets.UTF_8));
        }

        // then
        assertThat(rows("SELECT column_name FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'treatments'"))
                .doesNotContain("cancel_reason", "revision_no");
        assertThat(rows("SELECT treatment_comment FROM treatments")).containsExactly("적어 둔 소견");
    }

    @Test
    @DisplayName("받은 환자 정보의 확인 표는 비었을 때만 되돌려지고 다시 올리면 구조가 같으며 기록이 남으면 백업 표시 없이 지워지지 않는다")
    void patientChangeTableCanBeRolledBackOnlyWhenEmptyOrSaved() throws Exception {
        // given
        String shape = "SELECT CONCAT_WS('|', 'column', table_name, ordinal_position, column_name, column_type, is_nullable, "
                + "COALESCE(column_default, '없음'), COALESCE(collation_name, ''), column_comment) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "UNION ALL SELECT CONCAT_WS('|', 'index', table_name, index_name, non_unique, seq_in_index, column_name) "
                + "FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "UNION ALL SELECT CONCAT_WS('|', 'reference', table_name, constraint_name, referenced_table_name) "
                + "FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() ORDER BY 1";
        Path up = MigrationSql.upgradeFiles().stream().filter(path -> path.endsWith("up9__exchange.sql")).findFirst().orElseThrow();
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down9__exchange.sql")).findFirst().orElseThrow();
        applyBundle();
        List<String> installed = rows(shape);
        String message = "INSERT INTO hl7_inbound_messages (control_id, payload_sha256, message_type, ack_code, ack_message, received_by, received_at) "
                + "VALUES ('C1', 'a', 'ADT^A04', 'AA', 'ack', 1, NOW(6))";
        String change = "INSERT INTO hl7_patient_change (message_id, intt_cd, status, created_at) SELECT message_id, 'T001', 'PENDING', NOW(6) FROM hl7_inbound_messages";

        // when
        run(down, down);
        List<String> removed = rows(shape);
        run(up, up);
        List<String> restored = rows(shape);
        execute(message, change);
        run(up);
        Throwable refused = catchThrowable(() -> run(down));
        List<String> kept = rows("SELECT CONCAT(status, ':', intt_cd) FROM hl7_patient_change");
        try (Connection connection = MYSQL.adminConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET @hl7_patient_change_saved := 1");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(down), StandardCharsets.UTF_8));
        }

        // then
        assertThat(removed).isEqualTo(installed.stream().filter(line -> !line.contains("|hl7_patient_change|")).toList());
        assertThat(installed).hasSizeGreaterThan(removed.size());
        assertThat(restored).isEqualTo(installed);
        assertThat(refused).hasStackTraceContaining("stopped_because_patient_changes_remain");
        assertThat(kept).containsExactly("PENDING:T001");
        assertThat(rows(shape)).isEqualTo(removed);
        assertThat(rows("SELECT control_id FROM hl7_inbound_messages")).containsExactly("C1");
    }

    @Test
    @DisplayName("급여 구분을 적용했는지 적는 칸은 지웠다가 다시 더해도 구조가 같고 새 기준으로 계산한 기록이 있으면 승인 표시 없이 지우지 않는다")
    void coverageColumnCanBeRolledBackOnlyWhenUnusedOrSaved() throws Exception {
        // given
        String shape = "SELECT CONCAT_WS('|', table_name, ordinal_position, column_name, column_type, is_nullable, COALESCE(column_default, '없음'), column_comment) "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() ORDER BY 1";
        Path up = MigrationSql.upgradeFiles().stream().filter(path -> path.endsWith("up10__coverage.sql")).findFirst().orElseThrow();
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down10__coverage.sql")).findFirst().orElseThrow();
        applyBundle();
        List<String> installed = rows(shape);
        String amounts = "SELECT CONCAT_WS(':', payment_id, payment_status, payment_total_amount, payment_self_pay, payment_current_money) FROM payment ORDER BY payment_id";

        // when
        run(down, down);
        List<String> removed = rows(shape);
        execute("SET FOREIGN_KEY_CHECKS = 0",
                "INSERT INTO payment (payment_date, payment_status, payment_total_amount, payment_self_pay, payment_current_money, treatment_id) VALUES (NOW(6), 'PAID', 10000, 2000, 2000, 1)");
        run(up, up);
        List<String> restored = rows(shape);
        List<String> old = rows("SELECT CONCAT(payment_id, ':', coverage_applied + 0) FROM payment");
        execute("SET FOREIGN_KEY_CHECKS = 0",
                "INSERT INTO payment (payment_date, payment_status, payment_total_amount, treatment_id, coverage_applied) VALUES (NOW(6), 'UNPAID', 5000, 2, b'1')",
                "INSERT INTO payment_recalculation_issue (payment_id, treatment_id, reason, status, failure_count, created_at, updated_at) VALUES (2, 2, 'COVERAGE_UNKNOWN', 'PENDING', 1, NOW(6), NOW(6))");
        List<String> before = rows(amounts);
        Throwable refused = catchThrowable(() -> run(down));
        List<String> kept = rows("SELECT CONCAT(reason, ':', status) FROM payment_recalculation_issue");
        try (Connection connection = MYSQL.adminConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET @payment_coverage_saved := 1");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(down), StandardCharsets.UTF_8));
        }

        // then
        assertThat(removed).isEqualTo(installed.stream().filter(line -> !line.contains("|coverage_applied|")).toList());
        assertThat(installed).hasSize(removed.size() + 1);
        assertThat(restored).isEqualTo(installed);
        assertThat(old).containsExactly("1:0");
        assertThat(refused).hasStackTraceContaining("stopped_because_coverage_records_remain");
        assertThat(kept).containsExactly("COVERAGE_UNKNOWN:PENDING");
        assertThat(rows(shape)).isEqualTo(removed);
        assertThat(rows(amounts)).isEqualTo(before).hasSize(2);
        assertThat(rows("SELECT CONCAT(reason, ':', status) FROM payment_recalculation_issue")).containsExactly("BASIS_UNKNOWN:PENDING");
    }

    @Test
    @DisplayName("통계 적재용 색인 아홉 개는 되돌리기와 올리기를 두 번씩 실행해도 나머지 색인과 함께 처음 구조로 돌아온다")
    void statisticsIndexesCanBeRolledBackAndAddedAgain() throws Exception {
        // given
        String shape = "SELECT CONCAT_WS(':', table_name, index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index)) FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() GROUP BY table_name, index_name, non_unique ORDER BY table_name, index_name";
        List<String> added = List.of("check_in:idx_check_in_check_in_date:1:check_in_date", "check_in:idx_check_in_last_modified_date:1:last_modified_date",
                "examination_result:idx_examination_result_cancelled_at:1:cancelled_at",
                "examination_result:idx_examination_result_last_modified_date:1:last_modified_date",
                "payment:idx_payment_last_modified_date:1:last_modified_date", "prescription:idx_prescription_last_modified_date:1:last_modified_date",
                "reservation:idx_reservation_last_modified_date:1:last_modified_date", "treatments:idx_treatments_last_modified_date:1:last_modified_date",
                "treatments:idx_treatments_treatment_date:1:treatment_date");
        Path up = MigrationSql.upgradeFiles().stream().filter(path -> path.endsWith("up11__statistics.sql")).findFirst().orElseThrow();
        Path down = MigrationSql.rollbackFiles().stream().filter(path -> path.endsWith("down11__statistics.sql")).findFirst().orElseThrow();
        applyBundle();
        List<String> installed = rows(shape);

        // when
        run(down, down);
        List<String> removed = rows(shape);
        run(up, up);

        // then
        assertThat(installed).containsAll(added);
        assertThat(removed).isEqualTo(installed.stream().filter(line -> !added.contains(line)).toList());
        assertThat(rows(shape)).isEqualTo(installed);
    }

    private static void execute(String... statements) throws SQLException {
        try (Connection connection = MYSQL.adminConnection(); Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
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
