package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.finance.certfee.CertificateFeeEntity;
import com.sleekydz86.finance.parking.ParkingIncidentEntity;
import com.sleekydz86.finance.parking.ParkingPassEntity;
import jakarta.persistence.Column;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class MigrationV53ToV62DirectMySqlTest {

    private static final String[] OWNED_TABLES = {
            "parking_exemption_incident", "parking_exemption_pass", "certificate_fee",
            "consent_instances", "document_versions", "medical_documents", "treatments", "patient"
    };

    private Connection connection;
    private Statement statement;

    @BeforeEach
    void setUp() throws Exception {
        String url = DirectMySqlTestSupport.jdbcUrl();
        DirectMySqlTestSupport.requireAllowedTarget(url);
        connection = DriverManager.getConnection(url,
                System.getenv(DirectMySqlTestSupport.USER_VARIABLE),
                System.getenv(DirectMySqlTestSupport.PASSWORD_VARIABLE));
        DirectMySqlTestSupport.requireAllowedConnection(connection);
        statement = connection.createStatement();
        dropOwned();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            dropOwned();
        } finally {
            statement.close();
            connection.close();
        }
    }

    private void dropOwned() throws SQLException {
        statement.execute("SET FOREIGN_KEY_CHECKS = 0");
        try {
            for (String table : OWNED_TABLES) {
                statement.execute("DROP TABLE IF EXISTS " + table);
            }
        } finally {
            statement.execute("SET FOREIGN_KEY_CHECKS = 1");
        }
    }

    private void run(String name) throws Exception {
        Path path = MigrationSql.upgrade(name);
        assertThat(Files.exists(path)).isTrue();
        ScriptUtils.executeSqlScript(connection, new FileSystemResource(path));
    }

    private long scalar(String sql) throws SQLException {
        try (ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getLong(1);
        }
    }

    private String text(String sql) throws SQLException {
        try (ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    private void legacySchemaAndData() throws SQLException {
        statement.execute("CREATE TABLE patient (patient_no BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE treatments (treatment_id BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE consent_instances (consent_id BIGINT PRIMARY KEY, document_id BIGINT NOT NULL, patient_no BIGINT NOT NULL)");
        statement.execute("INSERT INTO patient VALUES (1,'T001'),(2,'T002'),(3,NULL)");
        statement.execute("INSERT INTO treatments VALUES (10,'T001'),(11,'T002'),(12,NULL)");
        statement.execute("INSERT INTO medical_documents (document_id, patient_no, encounter_id, document_type, current_version, status, created_by, created_at) VALUES "
                + "(1,1,NULL,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(2,1,10,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(3,2,NULL,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(4,99,NULL,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(5,3,NULL,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(6,1,11,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(7,1,12,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(8,1,77,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(9,2,NULL,'SCAN',1,'ACTIVE',5,NOW(6)),"
                + "(10,1,NULL,'SCAN',1,'DELETED',5,NOW(6))");
        statement.execute("INSERT INTO consent_instances VALUES (1,9,1)");
    }

    @Test
    @DisplayName("문서 기관 칸과 문서 이관 SQL이 신규 설치에서 기관 칸을 만들고 두 번 실행해도 오류가 없다")
    void institutionColumnIsRepeatableOnFreshInstall() throws Exception {
        // given
        run("create_document_tables");

        // when
        run("add_medical_document_institution_column");
        run("add_medical_document_institution_column");

        // then
        assertThat(scalar("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'medical_documents' AND column_name = 'intt_cd' AND is_nullable = 'YES'")).isEqualTo(1);
        assertThat(scalar("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = 'medical_documents' AND index_name = 'idx_medical_documents_institution'")).isEqualTo(2);
    }

    @Test
    @DisplayName("문서 이관 SQL이 기존 문서를 기관에 귀속하거나 격리하고 합계가 실행 전과 같으며 재실행해도 변하지 않는다")
    void assignsAndQuarantinesWithReconciliation() throws Exception {
        // given
        run("create_document_tables");
        run("add_medical_document_institution_column");
        legacySchemaAndData();
        long totalBefore = scalar("SELECT COUNT(*) FROM medical_documents");
        long activeBefore = scalar("SELECT COUNT(*) FROM medical_documents WHERE status = 'ACTIVE'");

        // when
        run("assign_medical_document_institution");

        // then
        Map<Long, String> inst = new LinkedHashMap<>();
        Map<Long, String> status = new LinkedHashMap<>();
        try (ResultSet rs = statement.executeQuery("SELECT document_id, intt_cd, status FROM medical_documents ORDER BY document_id")) {
            while (rs.next()) {
                inst.put(rs.getLong(1), rs.getString(2));
                status.put(rs.getLong(1), rs.getString(3));
            }
        }
        assertThat(inst.get(1L)).isEqualTo("T001");
        assertThat(inst.get(2L)).isEqualTo("T001");
        assertThat(inst.get(3L)).isEqualTo("T002");
        assertThat(status.get(1L)).isEqualTo("ACTIVE");
        for (long quarantined : new long[]{4, 5, 6, 7, 8, 9}) {
            assertThat(status.get(quarantined)).as("document " + quarantined).isEqualTo("QUARANTINED");
            assertThat(inst.get(quarantined)).as("document " + quarantined).isNull();
        }
        assertThat(status.get(10L)).isEqualTo("DELETED");
        assertThat(inst.get(10L)).isNull();
        assertThat(scalar("SELECT COUNT(*) FROM medical_documents")).isEqualTo(totalBefore);
        long assigned = scalar("SELECT COUNT(*) FROM medical_documents WHERE status = 'ACTIVE' AND intt_cd IS NOT NULL");
        long quarantinedCount = scalar("SELECT COUNT(*) FROM medical_documents WHERE status = 'QUARANTINED'");
        assertThat(assigned + quarantinedCount).isEqualTo(activeBefore);
        assertThat(scalar("SELECT COUNT(*) FROM medical_documents WHERE status = 'ACTIVE' AND intt_cd IS NULL")).isZero();
        assertThat(scalar("SELECT COUNT(*) FROM medical_documents d JOIN patient p ON p.patient_no = d.patient_no "
                + "WHERE d.status = 'ACTIVE' AND d.intt_cd <> p.intt_cd")).isZero();

        String snapshot = text("SELECT GROUP_CONCAT(CONCAT(document_id,':',IFNULL(intt_cd,'-'),':',status) ORDER BY document_id) FROM medical_documents");
        run("assign_medical_document_institution");
        assertThat(text("SELECT GROUP_CONCAT(CONCAT(document_id,':',IFNULL(intt_cd,'-'),':',status) ORDER BY document_id) FROM medical_documents"))
                .isEqualTo(snapshot);
    }

    @Test
    @DisplayName("문서 이관 SQL이 빈 표에서도 오류 없이 끝난다")
    void documentAssignRunsOnEmptyTable() throws Exception {
        // given
        run("create_document_tables");
        run("add_medical_document_institution_column");
        statement.execute("CREATE TABLE patient (patient_no BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE treatments (treatment_id BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE consent_instances (consent_id BIGINT PRIMARY KEY, document_id BIGINT NOT NULL, patient_no BIGINT NOT NULL)");

        // when
        run("assign_medical_document_institution");

        // then
        assertThat(scalar("SELECT COUNT(*) FROM medical_documents")).isZero();
    }

    @Test
    @DisplayName("수수료와 면제권 SQL이 신규 설치에서 표와 유일 키를 만들고 두 번 실행해도 오류가 없다")
    void feeAndParkingSqlCreateTablesAndAreRepeatable() throws Exception {
        // given
        String[] scripts = {"create_certificate_fee_table", "create_parking_exemption_pass_table",
                "create_parking_exemption_incident_table"};

        // when
        for (String script : scripts) {
            run(script);
            run(script);
        }

        // then
        assertThat(scalar("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name IN "
                + "('certificate_fee','parking_exemption_pass','parking_exemption_incident')")).isEqualTo(3);
        for (String key : new String[]{"uk_certificate_fee_active", "uk_certificate_fee_approval"}) {
            assertThat(scalar("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                    + "AND table_name = 'certificate_fee' AND index_name = '" + key + "' AND non_unique = 0")).isEqualTo(1);
        }
        for (String key : new String[]{"uk_pass_source_once", "uk_pass_patient_day", "uk_pass_vehicle_day"}) {
            assertThat(scalar("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                    + "AND table_name = 'parking_exemption_pass' AND index_name = '" + key + "' AND non_unique = 0")).isEqualTo(1);
        }
        assertThat(scalar("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = 'parking_exemption_incident' AND index_name = 'uk_parking_incident_pass_type' AND non_unique = 0"))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("사용 상태만 받던 문서 상태 칸도 넓힌 뒤 격리하고 문서를 잃지 않는다")
    void narrowStatusColumnIsWidenedBeforeQuarantine() throws Exception {
        // given
        run("create_document_tables");
        statement.execute("ALTER TABLE medical_documents MODIFY COLUMN status ENUM('ACTIVE') NOT NULL");
        run("add_medical_document_institution_column");
        statement.execute("CREATE TABLE patient (patient_no BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE treatments (treatment_id BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL)");
        statement.execute("CREATE TABLE consent_instances (consent_id BIGINT PRIMARY KEY, document_id BIGINT NOT NULL, patient_no BIGINT NOT NULL)");
        statement.execute("INSERT INTO patient VALUES (1,'T001'),(2,NULL)");
        statement.execute("INSERT INTO medical_documents (document_id, patient_no, document_type, current_version, status, created_by, created_at) VALUES "
                + "(1,1,'SCAN',1,'ACTIVE',5,NOW(6)),(2,2,'SCAN',1,'ACTIVE',5,NOW(6))");
        Throwable narrow = catchThrowable(() -> run("assign_medical_document_institution"));

        // when
        run("expand_document_status_column");
        run("expand_document_status_column");
        run("assign_medical_document_institution");

        // then
        assertThat(narrow).isNotNull();
        assertThat(scalar("SELECT COUNT(*) FROM medical_documents")).isEqualTo(2);
        assertThat(text("SELECT status FROM medical_documents WHERE document_id = 1")).isEqualTo("ACTIVE");
        assertThat(text("SELECT status FROM medical_documents WHERE document_id = 2")).isEqualTo("QUARANTINED");
    }

    @Test
    @DisplayName("수수료 표가 유효 청구 키와 승인 키 중복을 막고 빈 키는 여러 건 허용한다")
    void certificateFeeConstraintsWork() throws Exception {
        // given
        run("create_certificate_fee_table");
        String head = "INSERT INTO certificate_fee (intt_cd, doc_type, certificate_id, certificate_number, patient_no, billed_amount, "
                + "policy_version, status, active_key, approval_key, version, created_by, created_at) VALUES ";
        statement.execute(head + "('T001','DIAG',1,'N1',1,100,'v1','UNPAID','T001:DIAG:1',NULL,0,5,NOW(6))");

        // when
        Throwable duplicateActive = catchThrowable(() -> statement.execute(
                head + "('T001','DIAG',1,'N1',1,100,'v1','UNPAID','T001:DIAG:1',NULL,0,5,NOW(6))"));
        statement.execute(head + "('T001','DIAG',1,'N1',1,100,'v1','CANCELLED',NULL,NULL,0,5,NOW(6))");
        statement.execute(head + "('T001','DIAG',1,'N1',1,100,'v1','CANCELLED',NULL,NULL,0,5,NOW(6))");
        statement.execute(head + "('T001','DIAG',2,'N2',1,100,'v1','PAID','T001:DIAG:2','T001:CARD:A1:d',0,5,NOW(6))");
        Throwable duplicateApproval = catchThrowable(() -> statement.execute(
                head + "('T001','DIAG',3,'N3',1,100,'v1','PAID','T001:DIAG:3','T001:CARD:A1:d',0,5,NOW(6))"));

        // then
        assertThat(duplicateActive).isNotNull();
        assertThat(duplicateApproval).isNotNull();
        assertThat(scalar("SELECT COUNT(*) FROM certificate_fee")).isEqualTo(4);
    }

    @Test
    @DisplayName("면제권과 사고 표가 면제권 중복 발급과 이상 기록 중복을 막는다")
    void parkingConstraintsWork() throws Exception {
        // given
        run("create_parking_exemption_pass_table");
        run("create_parking_exemption_incident_table");
        String head = "INSERT INTO parking_exemption_pass (intt_cd, certificate_id, certificate_number, patient_no, vehicle_no_masked, "
                + "exempt_minutes, pass_date, valid_until, zone_id, policy_version, status, settlement_status, version, "
                + "source_once_key, active_patient_day_key, active_vehicle_day_key, issued_by, issued_at) VALUES ";
        String tail = ",60,'2026-12-21',NOW(6),'Asia/Seoul','v1','ISSUED','NONE',0,";
        statement.execute(head + "('T001',1,'N1',1,'12가****'" + tail + "'S1','P1','V1',5,NOW(6))");

        // when
        Throwable sameSource = catchThrowable(() -> statement.execute(head + "('T001',1,'N1',1,'12가****'" + tail + "'S1','P2','V2',5,NOW(6))"));
        Throwable samePatient = catchThrowable(() -> statement.execute(head + "('T001',2,'N2',1,'12가****'" + tail + "'S2','P1','V2',5,NOW(6))"));
        Throwable sameVehicle = catchThrowable(() -> statement.execute(head + "('T001',3,'N3',2,'12가****'" + tail + "'S3','P3','V1',5,NOW(6))"));
        statement.execute(head + "('T001',4,'N4',3,'12가****'" + tail + "'S4',NULL,NULL,5,NOW(6))");
        statement.execute(head + "('T001',5,'N5',4,'12가****'" + tail + "'S5',NULL,NULL,5,NOW(6))");
        statement.execute("INSERT INTO parking_exemption_incident (intt_cd, pass_id, incident_type, created_at) VALUES ('T001',1,'USED_THEN_REVOKED',NOW(6))");
        Throwable sameIncident = catchThrowable(() -> statement.execute(
                "INSERT INTO parking_exemption_incident (intt_cd, pass_id, incident_type, created_at) VALUES ('T001',1,'USED_THEN_REVOKED',NOW(6))"));

        // then
        assertThat(sameSource).isNotNull();
        assertThat(samePatient).isNotNull();
        assertThat(sameVehicle).isNotNull();
        assertThat(sameIncident).isNotNull();
        assertThat(scalar("SELECT COUNT(*) FROM parking_exemption_pass")).isEqualTo(3);
    }

    @Test
    @DisplayName("엔티티가 쓰는 모든 열 이름이 마이그레이션 SQL 표에 존재한다")
    void entityColumnsExistInMigrationTables() throws Exception {
        // given
        run("create_certificate_fee_table");
        run("create_parking_exemption_pass_table");
        run("create_parking_exemption_incident_table");
        Map<String, Class<?>> mapping = new LinkedHashMap<>();
        mapping.put("certificate_fee", CertificateFeeEntity.class);
        mapping.put("parking_exemption_pass", ParkingPassEntity.class);
        mapping.put("parking_exemption_incident", ParkingIncidentEntity.class);

        for (Map.Entry<String, Class<?>> entry : mapping.entrySet()) {
            // when
            Set<String> actual = new HashSet<>();
            try (ResultSet rs = statement.executeQuery("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = '" + entry.getKey() + "'")) {
                while (rs.next()) {
                    actual.add(rs.getString(1).toLowerCase());
                }
            }
            Set<String> expected = new HashSet<>();
            for (Field field : entry.getValue().getDeclaredFields()) {
                Column column = field.getAnnotation(Column.class);
                if (column != null && !column.name().isEmpty()) {
                    expected.add(column.name().toLowerCase());
                }
            }

            // then
            assertThat(expected).as(entry.getKey()).isNotEmpty();
            assertThat(actual).as(entry.getKey()).containsAll(expected);
        }
    }
}
