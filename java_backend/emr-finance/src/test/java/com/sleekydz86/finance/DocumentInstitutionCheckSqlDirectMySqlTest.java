package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.MigrationSql;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("의료 문서 기관 사후 대조 P54")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class DocumentInstitutionCheckSqlDirectMySqlTest {

    private static final Path MYSQL = Path.of("..", "db", "mysql");
    private static final String[] OWNED_TABLES = {
            "consent_instances", "document_versions", "medical_documents", "treatments", "check_in", "patient"
    };

    private static final int SUMMARY_QUERIES = 3;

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
        ScriptUtils.executeSqlScript(connection, new FileSystemResource(MigrationSql.upgrade("create_document_tables")));
        ScriptUtils.executeSqlScript(connection, new FileSystemResource(MigrationSql.upgrade("add_medical_document_institution_column")));
        statement.execute("CREATE TABLE check_in (check_in_id BIGINT PRIMARY KEY, patient_no BIGINT NOT NULL)");
        statement.execute("CREATE TABLE consent_instances (consent_id BIGINT PRIMARY KEY, document_id BIGINT NULL, patient_no BIGINT NOT NULL, treatment_id BIGINT NULL)");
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

    private void parents(String collation) throws SQLException {
        statement.execute("CREATE TABLE patient (patient_no BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL) "
                + "DEFAULT CHARSET = utf8mb4 COLLATE = " + collation);
        statement.execute("CREATE TABLE treatments (treatment_id BIGINT PRIMARY KEY, intt_cd VARCHAR(10) NULL, patient_no BIGINT NULL, check_in_id BIGINT NULL) "
                + "DEFAULT CHARSET = utf8mb4 COLLATE = " + collation);
        statement.execute("INSERT INTO patient VALUES (1,'T001'),(2,'T002'),(3,NULL),(4,'T001')");
        statement.execute("INSERT INTO check_in VALUES (100,1),(101,4)");
        statement.execute("INSERT INTO treatments VALUES (10,'T001',1,NULL),(11,'T002',1,NULL),(12,NULL,1,NULL),"
                + "(13,'T001',4,NULL),(14,'T001',NULL,100),(15,'T001',NULL,101),(16,'T001',1,101),(17,'T001',NULL,NULL)");
    }

    private void document(long id, long patientNo, Long encounterId, String institution, String status) throws SQLException {
        statement.execute("INSERT INTO medical_documents (document_id, patient_no, encounter_id, document_type, current_version, status, created_by, created_at, intt_cd) VALUES ("
                + id + "," + patientNo + "," + encounterId + ",'SCAN',1,'" + status + "',5,NOW(6),"
                + (institution == null ? "NULL" : "'" + institution + "'") + ")");
    }

    private Map<Integer, List<String>> problems() throws Exception {
        String script = Files.readString(MYSQL.resolve("precheck/P54__Check_medical_document_institution_after_assign.sql"));
        List<String> queries = Arrays.stream(script.replaceAll("(?m)^\\s*--.*$", "").split(";"))
                .map(String::strip).filter(query -> !query.isEmpty()).toList();
        assertThat(queries).hasSizeGreaterThan(SUMMARY_QUERIES);
        assertThat(queries).allSatisfy(query -> assertThat(query).startsWith("SELECT"));
        Map<Integer, List<String>> found = new TreeMap<>();
        for (int index = SUMMARY_QUERIES; index < queries.size(); index++) {
            try (ResultSet rows = statement.executeQuery(queries.get(index))) {
                boolean explained = false;
                for (int column = 1; column <= rows.getMetaData().getColumnCount(); column++) {
                    explained |= rows.getMetaData().getColumnLabel(column).equals("reason");
                }
                List<String> lines = new ArrayList<>();
                while (rows.next()) {
                    lines.add(rows.getLong("document_id") + (explained ? " " + rows.getString("reason") : ""));
                }
                if (!lines.isEmpty()) {
                    found.put(index + 1, lines);
                }
            }
        }
        return found;
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"utf8mb4_0900_ai_ci", "utf8mb4_unicode_ci"})
    @DisplayName("환자와 진료와 동의서가 어긋난 문서를 빠짐없이 찾고 정상 문서는 찾지 않는다")
    void findsEveryMismatch(String collation) throws Exception {
        // given
        parents(collation);
        document(1, 1, null, "T001", "ACTIVE");
        document(2, 1, 10L, "T001", "ACTIVE");
        document(3, 1, 14L, "T001", "ACTIVE");
        document(4, 99, null, null, "QUARANTINED");
        document(5, 1, null, null, "DELETED");
        document(20, 1, null, null, "ACTIVE");
        document(21, 1, null, "T002", "ACTIVE");
        document(22, 3, null, "T001", "ACTIVE");
        document(23, 99, null, "T001", "ACTIVE");
        document(24, 1, 11L, "T001", "ACTIVE");
        document(25, 1, 12L, "T001", "ACTIVE");
        document(26, 1, 77L, "T001", "ACTIVE");
        document(27, 1, 13L, "T001", "ACTIVE");
        document(28, 1, 15L, "T001", "ACTIVE");
        document(29, 1, null, "T001", "ACTIVE");
        document(30, 1, 16L, "T001", "ACTIVE");
        document(31, 1, 17L, "T001", "ACTIVE");
        for (long id = 32; id <= 37; id++) {
            document(id, 1, null, "T001", "ACTIVE");
        }
        statement.execute("INSERT INTO consent_instances VALUES (1,29,4,NULL),(2,1,1,10),(3,3,1,NULL),(4,NULL,1,11),"
                + "(5,32,1,11),(6,33,1,77),(7,34,1,13),(8,35,1,12),(9,36,1,17),(10,37,1,16)");

        // when
        Map<Integer, List<String>> found = problems();

        // then
        assertThat(found).isEqualTo(Map.of(
                4, List.of("20"),
                5, List.of("20 환자 기관 다름", "21 환자 기관 다름", "22 환자 기관 비어 있음", "23 환자 없음"),
                6, List.of("24 진료 기관 다름", "25 진료 기관 비어 있음", "26 진료 없음"),
                7, List.of("27", "28", "30", "31"),
                8, List.of("29"),
                9, List.of("32 진료 기관 다름", "33 진료 없음", "34 진료 환자 다름", "35 진료 기관 비어 있음",
                        "36 진료 환자 알 수 없음", "37 진료 환자 다름")));
    }

    @Test
    @DisplayName("표마다 정렬 규칙이 달라도 멈추지 않고 다른 기관 문서를 찾는다")
    void worksAcrossCollations() throws Exception {
        // given
        parents("utf8mb4_0900_ai_ci");
        statement.execute("ALTER TABLE medical_documents CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        document(1, 1, 10L, "T001", "ACTIVE");
        document(21, 1, null, "T002", "ACTIVE");

        // when
        Map<Integer, List<String>> found = problems();

        // then
        assertThat(found).isEqualTo(Map.of(5, List.of("21 환자 기관 다름")));
    }
}
