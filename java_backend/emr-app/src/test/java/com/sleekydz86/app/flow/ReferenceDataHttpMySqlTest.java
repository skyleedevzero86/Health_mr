package com.sleekydz86.app.flow;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.junit.jupiter.api.extension.ExtendWith;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, ReferenceDataHttpMySqlTest.RedisWiring.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "spring.mail.host=127.0.0.1", "spring.mail.port=1", "qualification.mock-api-url=http://127.0.0.1:1",
                "rate-limit.per-user=1000000", "rate-limit.per-institution=1000000"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
@ExtendWith(OutputCaptureExtension.class)
@ExtendWith(RejectionReasons.class)
class ReferenceDataHttpMySqlTest {

    private static final String HOME = "T001";
    private static final String OTHER = "T002";
    private static final List<String> ROLES = List.of("ADMIN", "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS");
    private static final String CARE_FILE = "/data/국민건강보험공단_장애인 건강주치의 의료기관 목록_20250721.csv";
    private static int sequence = 1;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("reference_data")
            .withUsername("test")
            .withPassword("test");

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @TestConfiguration
    static class RedisWiring {
        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return new LettuceConnectionFactory(REDIS.configuration());
        }

        @Bean
        StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory) {
            StringRedisTemplate template = new StringRedisTemplate();
            template.setKeySerializer(new PrefixedStringRedisSerializer());
            template.setHashKeySerializer(new PrefixedStringRedisSerializer());
            template.setConnectionFactory(factory);
            template.afterPropertiesSet();
            return template;
        }
    }

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private com.sleekydz86.emrclinical.treatment.inpatient.statistics.service.InpatientStatisticsImportService inpatientImportService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.sleekydz86.core.security.jwt.TokenBlacklistService revocations;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private JdbcTemplate jdbc;

    @BeforeAll
    static void createSchemaAndStaff() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : MigrationSql.newDatabase()) {
                if (Files.readAllLines(file).stream().anyMatch(line -> !line.isBlank() && !line.startsWith("--"))) {
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
                }
            }
            JdbcTemplate setup = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            setup.update("INSERT INTO department (department_code, department_name, department_type) VALUES ('INTERNAL', '내과', 'CLINICAL')");
            for (String institution : List.of(HOME, OTHER)) {
                setup.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) VALUES (?, ?, true, ?)",
                        institution, "한빛병원" + institution, institution);
                for (String role : ROLES) {
                    setup.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                            + "SELECT ?, '정해인', 'unusable', ?, 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'",
                            role + "-" + institution, role, institution);
                }
            }
            setup.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                    + "SELECT u.id, i.institution_id, true FROM `user` u JOIN institution i ON i.institution_code = u.intt_cd");
            setup.update("INSERT INTO institution_department (institution_id, department_id, is_active) SELECT i.institution_id, d.id, 1 FROM institution i CROSS JOIN department d");
        }
    }

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Autowired
    @Qualifier("mysqlEntityManagerFactory")
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Autowired
    private com.sleekydz86.core.security.encryption.EncryptionService encryptionService;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Autowired
    private com.sleekydz86.core.security.keycheck.KeyCheckDataProbe keyProbe;

    private com.sleekydz86.core.security.encryption.MarkedSecretConverter secrets;

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        secrets = new com.sleekydz86.core.security.encryption.MarkedSecretConverter(encryptionService);
    }

    @ParameterizedTest(name = "{0} 주민번호={1} 연락처={2} 이메일={3} 주소={4}")
    @CsvSource({
            "DOCTOR,원문 아님,*******,ga***@example.com,서울시 강남 ***",
            "NURSE,원문 아님,원문,ga***@example.com,서울시 강남 ***",
            "STAFF,원문,원문,원문,원문",
            "PHARMACIST,원문 아님,*******,ga***@example.com,서울시 강남 ***",
            "MEDICAL_RECORDS,원문,*******,ga***@example.com,원문",
            "ADMIN,원문,원문,원문,원문"
    })
    @DisplayName("MySQL 에 암호화해 저장한 환자의 상세 응답이 역할마다 규칙표대로 가려지고 원문이 응답 어디에도 섞이지 않는다")
    void patientDetailFollowsRole(String role, String rrn, String tel, String email, String address) throws Exception {
        // given
        String street = "서울시 강남구 테헤란로 123";
        long patient = patient(street);
        String number = String.format("001300-%07d", 9_000_800 + sequence);
        String phone = String.format("0100000%04d", 8000 + sequence);
        String mail = "gap" + sequence + "@example.com";

        // when
        String raw = body(role, HOME, "GET", "/api/patient/" + patient, 200, null);
        JsonNode shown = json.readTree(raw);

        // then
        assertThat(shown.path("patientRrn").asText()).isEqualTo(rrn.equals("원문") ? number : number.substring(0, 8) + "******");
        assertThat(shown.path("patientTel").asText()).isEqualTo(tel.equals("원문") ? phone : tel + phone.substring(7));
        assertThat(shown.path("patientEmail").asText()).isEqualTo(email.equals("원문") ? mail : email);
        assertThat(shown.path("patientAddress").asText()).isEqualTo(address.equals("원문") ? street : address);
        assertThat(raw.contains(number)).isEqualTo(rrn.equals("원문"));
        assertThat(raw.contains(phone)).isEqualTo(tel.equals("원문"));
        assertThat(raw.contains(mail)).isEqualTo(email.equals("원문"));
        assertThat(raw.contains(street)).isEqualTo(address.equals("원문"));
        String stored = jdbc.queryForObject("SELECT CONCAT_WS(' ', patient_rrn, patient_tel) FROM patient WHERE patient_no = ?",
                String.class, patient);
        assertThat(stored).isNotBlank().doesNotContain(number).doesNotContain(phone);
    }

    @Test
    @DisplayName("환자 목록과 최근 환자와 조건 검색은 관리자만 연락처와 이메일 원문을 보고 주민번호는 누구에게도 나오지 않는다")
    void patientListsNeverShowOriginals() throws Exception {
        // given
        long patient = patient("서울시 강남구 테헤란로 123");
        String number = String.format("001300-%07d", 9_000_800 + sequence);
        String phone = String.format("0100000%04d", 8000 + sequence);
        String mail = "gap" + sequence + "@example.com";

        for (String role : ROLES) {
            // when
            List<String> lists = List.of(body(role, HOME, "GET", "/api/patient?page=0&size=100", 200, null),
                    body(role, HOME, "GET", "/api/patient/recent?days=7", 200, null),
                    body(role, HOME, "POST", "/api/patient/search/advanced", 200, Map.of("name", "남도현")));

            // then
            for (String list : lists) {
                assertThat(list).as(role).contains("\"patientNo\":" + patient).doesNotContain(number);
                assertThat(list.contains(phone)).as(role).isEqualTo(role.equals("ADMIN"));
                assertThat(list.contains(mail)).as(role).isEqualTo(role.equals("ADMIN"));
                assertThat(list.contains("*******" + phone.substring(7))).as(role).isNotEqualTo(role.equals("ADMIN"));
            }
        }
    }

    @Test
    @DisplayName("진료과는 관리자만 등록하고 고치며 같은 코드와 같은 이름은 거절되고 진료과가 늘지 않는다")
    void departmentsAreManagedByAdmin() throws Exception {
        // given
        Map<String, String> request = Map.of("code", "DERMA", "name", "피부과", "engName", "Dermatology", "type", "CLINICAL");
        for (String role : ROLES.subList(1, ROLES.size())) {
            call(role, HOME, "POST", "/api/departments", 403, request);
        }

        // when
        long created = call("ADMIN", HOME, "POST", "/api/departments", 201, request).path("id").asLong();
        call("ADMIN", HOME, "POST", "/api/departments", 409, Map.of("code", "DERMA", "name", "피부미용과", "type", "CLINICAL"));
        call("ADMIN", HOME, "POST", "/api/departments", 409, Map.of("code", "DERMA2", "name", "피부과", "type", "CLINICAL"));
        call("ADMIN", HOME, "POST", "/api/departments", 400, Map.of("code", "EMPTY", "name", " ", "type", "CLINICAL"));
        call("ADMIN", HOME, "PUT", "/api/departments/" + created, 200, Map.of("name", "피부진료과"));
        call("ADMIN", HOME, "PUT", "/api/departments/" + created, 409, Map.of("name", "내과"));
        call("ADMIN", HOME, "PUT", "/api/departments/" + created, 400, Map.of("name", " "));
        call("ADMIN", HOME, "PUT", "/api/departments/999999", 404, Map.of("name", "없는과"));
        call("STAFF", HOME, "PUT", "/api/departments/" + created, 403, Map.of("name", "원무가바꿈"));

        // then
        assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', department_code, department_name, department_eng_name, department_type) FROM department ORDER BY id",
                String.class)).containsExactly("INTERNAL 내과 CLINICAL", "DERMA 피부진료과 Dermatology CLINICAL");
        assertThat(body("STAFF", HOME, "GET", "/api/departments", 200, null)).contains("피부진료과").contains("내과");
    }

    @Test
    @DisplayName("장비를 등록하고 고치면 병원과 등록한 시각은 그대로고 다른 병원은 보거나 고치거나 지우지 못한다")
    void equipmentBelongsToHospital() throws Exception {
        // given
        long equipment = equipment("초음파 진단기");
        String registered = jdbc.queryForObject("SELECT created_date FROM equipment WHERE equipment_id = ?", String.class, equipment);

        // when
        call("STAFF", HOME, "POST", "/api/equipment/update/" + equipment, 200, Map.of("equipmentLocation", "3층 검사실", "equipmentState", "MAINTENANCE"));
        call("DOCTOR", HOME, "POST", "/api/equipment/update/" + equipment, 403, Map.of("equipmentState", "BROKEN"));
        call("STAFF", HOME, "GET", "/api/equipment/read/" + equipment, 200, null);
        call("STAFF", OTHER, "GET", "/api/equipment/read/" + equipment, 404, null);
        call("STAFF", OTHER, "POST", "/api/equipment/update/" + equipment, 404, Map.of("equipmentState", "BROKEN"));
        call("ADMIN", OTHER, "POST", "/api/equipment/delete/" + equipment, 404, Map.of());
        call("STAFF", HOME, "POST", "/api/equipment/delete/" + equipment, 403, Map.of());

        // then
        assertThat(body("STAFF", OTHER, "GET", "/api/equipment/read/all", 200, null)).doesNotContain("초음파 진단기");
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS('|', intt_cd, equipment_name, equipment_location, equipment_state, created_date) "
                + "FROM equipment WHERE equipment_id = ?", String.class, equipment))
                .isEqualTo(HOME + "|초음파 진단기|3층 검사실|MAINTENANCE|" + registered);
        call("ADMIN", HOME, "POST", "/api/equipment/delete/" + equipment, 200, Map.of());
        call("STAFF", HOME, "GET", "/api/equipment/read/" + equipment, 404, null);
    }

    @Test
    @DisplayName("장비 상태가 틀리거나 필수 칸이 비었거나 이름만 바꾸면 서버 오류가 아니라 입력 오류로 알리고 저장하지 않는다")
    void wrongEquipmentInputIsRefused() throws Exception {
        // given
        long equipment = equipment("심전도기");

        // when
        List<Integer> refused = List.of(
                status("STAFF", HOME, "POST", "/api/equipment/update/" + equipment, Map.of("equipmentState", "모름")),
                status("STAFF", HOME, "POST", "/api/equipment/update/" + equipment, Map.of("equipmentName", "새 심전도기")),
                status("STAFF", HOME, "POST", "/api/equipment/register", Map.of("equipmentName", "이름만")));

        // then
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS('|', equipment_name, equipment_state) FROM equipment WHERE equipment_id = ?", String.class, equipment))
                .isEqualTo("심전도기|AVAILABLE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE equipment_name = '이름만'", Integer.class)).isZero();
        assertThat(refused).containsOnly(400);
    }

    @Test
    @DisplayName("점검 일지는 장비와 날짜와 기간으로 찾고 고쳐도 등록 정보가 남으며 다른 병원에는 없고 일지가 있는 장비는 지워지지 않는다")
    void journalsFollowEquipment() throws Exception {
        // given
        long equipment = equipment("혈압계");
        Long nurse = idOf("NURSE", HOME);
        long first = journal(equipment, nurse, "2026-12-01", "정상");
        long second = journal(equipment, nurse, "2026-12-15", "교정 필요");
        call("NURSE", OTHER, "POST", "/api/equipment/journal/register", 404, Map.of("equipmentId", equipment, "userId", idOf("NURSE", OTHER),
                "equipmentInspectionDate", "2026-12-20", "equipmentInspectionResult", "정상"));

        // when
        JsonNode period = call("NURSE", HOME, "GET", "/api/equipment/journal/equipment/" + equipment + "/period?start=2026-12-10&end=2026-12-31", 200, null).path("data");
        JsonNode day = call("NURSE", HOME, "GET", "/api/equipment/journal/date/2026-12-01", 200, null).path("data");
        call("NURSE", HOME, "PUT", "/api/equipment/journal/" + second, 200, Map.of("equipmentInspectionResult", "교정 완료"));
        call("NURSE", HOME, "GET", "/api/equipment/journal/" + first, 200, null);
        call("NURSE", OTHER, "GET", "/api/equipment/journal/" + first, 404, null);
        call("NURSE", OTHER, "PUT", "/api/equipment/journal/" + first, 404, Map.of("equipmentInspectionResult", "바뀜"));
        call("STAFF", OTHER, "DELETE", "/api/equipment/journal/" + first, 404, null);
        call("NURSE", HOME, "DELETE", "/api/equipment/journal/" + first, 403, null);
        call("ADMIN", HOME, "POST", "/api/equipment/delete/" + equipment, 409, Map.of());

        // then
        assertThat(period).hasSize(1);
        assertThat(period.get(0).path("equipmentJournalId").asLong()).isEqualTo(second);
        assertThat(day).hasSize(1);
        assertThat(day.get(0).path("equipmentJournalId").asLong()).isEqualTo(first);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', intt_cd, equipment_inspection_date, equipment_inspection_result, user_id = ?, created_date IS NOT NULL) "
                + "FROM equipment_journal WHERE equipment_id = ? ORDER BY equipment_journal_id", String.class, nurse, equipment))
                .containsExactly(HOME + "|2026-12-01|정상|1|1", HOME + "|2026-12-15|교정 완료|1|1");
        call("STAFF", HOME, "DELETE", "/api/equipment/journal/" + first, 200, null);
        call("STAFF", HOME, "DELETE", "/api/equipment/journal/" + second, 200, null);
        call("ADMIN", HOME, "POST", "/api/equipment/delete/" + equipment, 200, Map.of());
    }

    @Test
    @DisplayName("장애 정보는 등록하고 고치고 지울 수 있고 다른 병원은 볼 수 없으며 본 사람과 환자 번호가 조회 기록에 남는다")
    void disabilityLifecycle() throws Exception {
        // given
        long patient = patient("광주광역시 남구 대남대로 10");
        call("NURSE", HOME, "POST", "/api/disability/register", 201, disability(patient));
        String registered = jdbc.queryForObject("SELECT created_date FROM disability WHERE patient_no = ?", String.class, patient);

        // when
        JsonNode read = call("DOCTOR", HOME, "GET", "/api/disability/read/" + patient, 200, null).path("data");
        call("DOCTOR", OTHER, "GET", "/api/disability/read/" + patient, 404, null);
        call("NURSE", OTHER, "POST", "/api/disability/update/" + patient, 404, Map.of("disabilityGrade", "1급"));
        call("ADMIN", OTHER, "POST", "/api/disability/delete/" + patient, 404, Map.of());
        call("PHARMACIST", HOME, "GET", "/api/disability/read/" + patient, 403, null);
        call("NURSE", HOME, "POST", "/api/disability/update/" + patient, 200, Map.of("disabilityGrade", "2급", "disabilityDeviceYN", "N"));

        // then
        assertThat(read.path("disabilityGrade").asText()).isEqualTo("3급");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'READ' AND entity_type = 'Disability' AND entity_id = ? AND user_id = ?",
                Integer.class, "patient:" + patient, idOf("DOCTOR", HOME))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS('|', disability_grade, disability_type, assistive_device_YN + 0, IFNULL(disability_device_type, '없음')) "
                + "FROM disability WHERE patient_no = ?", String.class, patient)).isEqualTo("2급|지체|0|없음");
        assertThat(jdbc.queryForObject("SELECT created_date FROM disability WHERE patient_no = ?", String.class, patient)).isEqualTo(registered);
        call("ADMIN", HOME, "POST", "/api/disability/delete/" + patient, 200, Map.of());
        call("DOCTOR", HOME, "GET", "/api/disability/read/" + patient, 404, null);
    }

    @Test
    @DisplayName("이미 등록한 환자와 틀린 장애 등급은 서버 오류가 아니라 입력 오류로 알리고 한 건만 남는다")
    void wrongDisabilityInputIsRefused() throws Exception {
        // given
        long patient = patient("광주광역시 남구 대남대로 11");
        long another = patient("광주광역시 남구 대남대로 12");
        call("NURSE", HOME, "POST", "/api/disability/register", 201, disability(patient));

        // when
        int repeated = status("NURSE", HOME, "POST", "/api/disability/register", disability(patient));
        int wrong = status("NURSE", HOME, "POST", "/api/disability/register", Map.of("patientNo", another, "disabilityGrade", "심함",
                "disabilityType", "지체", "disabilityDeviceYN", "N"));

        // then
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM disability WHERE patient_no IN (?, ?)", Integer.class, patient, another)).isEqualTo(1);
        assertThat(List.of(repeated, wrong)).isSubsetOf(400, 409);
    }

    @Test
    @DisplayName("주치의 의료기관 공공 자료를 넣으면 건수가 맞고 같은 시와 구의 기관이 먼저 추천된다")
    void careInstitutionsAreImportedAndRecommended() throws Exception {
        // given
        byte[] file = careFile();
        long rows = new String(file, StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank()).count() - 1;
        long patient = patient("광주광역시 남구 대남대로 13");
        call("NURSE", HOME, "POST", "/api/disability/register", 201, disability(patient));

        // when
        int denied = upload("STAFF", file);
        int first = upload("ADMIN", file);
        int again = upload("ADMIN", file);
        JsonNode recommended = call("DOCTOR", HOME, "GET", "/api/disability/" + patient + "/recommendations", 200, null).path("data").path("recommendedInstitutions");

        // then
        assertThat(List.of(denied, first, again)).containsExactly(403, 200, 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM disability_care_institution", Long.class)).isEqualTo(rows);
        long near = jdbc.queryForObject("SELECT COUNT(*) FROM disability_care_institution WHERE service_type IN ('주장애관리', '통합관리') "
                + "AND address LIKE '광주광역시 남구%'", Long.class);
        List<String> addresses = recommended.findValuesAsText("address");
        assertThat(near).isPositive();
        assertThat(addresses).isNotEmpty().hasSizeLessThanOrEqualTo(10).allMatch(address -> address.startsWith("광주광역시"));
        assertThat(addresses.subList(0, (int) Math.min(near, addresses.size()))).allMatch(address -> address.startsWith("광주광역시 남구"));
    }

    @Test
    @DisplayName("빈 파일이나 제목만 있는 파일을 올리면 거절하고 넣어 둔 의료기관이 지워지지 않는다")
    void emptyCareFileKeepsRows() throws Exception {
        // given
        assertThat(upload("ADMIN", careFile())).isEqualTo(200);
        Long before = jdbc.queryForObject("SELECT COUNT(*) FROM disability_care_institution", Long.class);

        // when
        int empty = upload("ADMIN", new byte[0]);
        Long afterEmpty = jdbc.queryForObject("SELECT COUNT(*) FROM disability_care_institution", Long.class);
        int titleOnly = upload("ADMIN", "구분,요양기관명,서비스유형,주소\n".getBytes(StandardCharsets.UTF_8));
        Long afterTitle = jdbc.queryForObject("SELECT COUNT(*) FROM disability_care_institution", Long.class);

        // then
        assertThat(List.of(afterEmpty, afterTitle)).containsOnly(before);
        assertThat(List.of(empty, titleOnly)).containsOnly(400);
    }

    @Test
    @DisplayName("주소를 적지 않은 환자도 주치의 추천을 볼 수 있다")
    void recommendationWithoutAddress() throws Exception {
        // given
        assertThat(upload("ADMIN", careFile())).isEqualTo(200);
        long patient = patient(null);
        call("NURSE", HOME, "POST", "/api/disability/register", 201, disability(patient));

        // when
        int status = status("DOCTOR", HOME, "GET", "/api/disability/" + patient + "/recommendations", null);

        // then
        assertThat(status).isEqualTo(200);
    }

    @Test
    @DisplayName("계약처를 고치면 보낸 칸만 바뀌어 저장되고 관리자가 아니거나 다른 병원이거나 틀린 값이면 바뀌지 않는다")
    void contractUpdateIsStored() throws Exception {
        // given
        contract(8001, "새빛상사", 10);
        contract(8002, "한빛물산", 5);
        Map<String, Object> change = Map.of("contractName", "새빛산업", "contractRelationship", "협력사", "contractTelephone", "02-6200-3333", "contractDiscount", 20);

        // when
        call("STAFF", HOME, "PUT", "/api/contract/8001", 403, change);
        call("ADMIN", OTHER, "PUT", "/api/contract/8001", 404, change);
        call("ADMIN", HOME, "PUT", "/api/contract/8999", 404, change);
        call("ADMIN", HOME, "PUT", "/api/contract/8001", 400, Map.of("contractName", "새빛산업", "contractRelationship", "협력사", "contractDiscount", 101));
        call("ADMIN", HOME, "PUT", "/api/contract/8001", 400, Map.of("contractName", " ", "contractRelationship", "협력사"));
        String untouched = contractRow(8001);
        JsonNode changed = call("ADMIN", HOME, "PUT", "/api/contract/8001", 200, change).path("data");

        // then
        assertThat(untouched).isEqualTo(HOME + "|새빛상사|기업|10|남도현|ACTIVE");
        assertThat(contractRow(8001)).isEqualTo(HOME + "|새빛산업|협력사|20|남도현|ACTIVE");
        assertThat(changed.path("contractName").asText()).isEqualTo("새빛산업");
        assertThat(jdbc.queryForObject("SELECT contract_telephone FROM contract WHERE contract_code = 8001", String.class)).doesNotContain("6200");
        JsonNode detail = call("STAFF", HOME, "GET", "/api/contract/8001", 200, null).path("data");
        assertThat(detail.path("contractTelephone").asText().replace("-", "")).isEqualTo("0262003333");
        assertThat(contractRow(8002)).isEqualTo(HOME + "|한빛물산|기업|5|남도현|ACTIVE");
    }

    @Test
    @DisplayName("계약처 코드를 바꾸려 하거나 이미 있는 코드를 보내면 서버 오류가 아니라 안내로 답하고 계약처가 그대로다")
    void contractCodeChangeIsRefused() throws Exception {
        // given
        contract(8011, "가온상사", 10);
        contract(8012, "나래상사", 10);

        // when
        int moved = status("ADMIN", HOME, "PUT", "/api/contract/8011", Map.of("contractCode", 8019, "contractName", "가온상사", "contractRelationship", "기업"));
        int taken = status("ADMIN", HOME, "PUT", "/api/contract/8011", Map.of("contractCode", 8012, "contractName", "가온상사", "contractRelationship", "기업"));
        int same = status("ADMIN", HOME, "PUT", "/api/contract/8011", Map.of("contractCode", 8011, "contractName", "가온상회", "contractRelationship", "기업"));

        // then
        assertThat(jdbc.queryForList("SELECT contract_code FROM contract WHERE contract_code BETWEEN 8011 AND 8019 ORDER BY contract_code", Long.class))
                .containsExactly(8011L, 8012L);
        assertThat(moved).isEqualTo(400);
        assertThat(taken).isEqualTo(400);
        assertThat(same).isEqualTo(200);
    }

    @Test
    @DisplayName("환자가 쓰는 계약처는 지워지지 않고 쓰지 않는 계약처는 행을 남긴 채 사용 중지로 바뀌며 다시 켤 수 있다")
    void contractDeletionKeepsRow() throws Exception {
        // given
        contract(8021, "다온상사", 10);
        contract(8022, "라온상사", 10);
        long patient = patient("서울시 강남구 테헤란로 123");
        call("ADMIN", HOME, "POST", "/api/contract/relay", 201, Map.of("patientNo", patient, "contractCode", 8021));

        // when
        call("STAFF", HOME, "POST", "/api/contract/delete?contractCode=8022", 403, null);
        call("ADMIN", OTHER, "POST", "/api/contract/delete?contractCode=8022", 404, null);
        call("ADMIN", HOME, "POST", "/api/contract/delete?contractCode=8021", 400, null);
        String before = contractRow(8022);
        call("ADMIN", HOME, "POST", "/api/contract/delete?contractCode=8022", 200, null);

        // then
        assertThat(before).endsWith("|ACTIVE");
        assertThat(contractRow(8021)).isEqualTo(HOME + "|다온상사|기업|10|남도현|ACTIVE");
        assertThat(contractRow(8022)).isEqualTo(HOME + "|라온상사|기업|10|남도현|INACTIVE");
        assertThat(body("STAFF", HOME, "GET", "/api/contract/search?keyword=" + java.net.URLEncoder.encode("라온", StandardCharsets.UTF_8), 200, null))
                .doesNotContain("라온상사");
        call("ADMIN", HOME, "POST", "/api/contract/8022/activate", 200, null);
        assertThat(contractRow(8022)).endsWith("|ACTIVE");
        call("ADMIN", HOME, "POST", "/api/contract/8022/deactivate", 200, null);
        assertThat(contractRow(8022)).endsWith("|INACTIVE");
    }

    @Test
    @DisplayName("외국인 환자의 여권번호는 원무와 의무기록과 관리자만 원문을 보고 이름 검색에는 나오지 않으며 DB 에는 암호로 남는다")
    void passportFollowsRole() throws Exception {
        // given
        String passport = "M7654" + (3000 + sequence);
        long patient = patient("서울시 강남구 테헤란로 123", passport);

        for (String role : ROLES) {
            // when
            String detail = body(role, HOME, "GET", "/api/patient/" + patient, 200, null);
            String search = body(role, HOME, "POST", "/api/patient/search?patientName=" + encoded("남도현"), 200, null);

            // then
            boolean plain = List.of("ADMIN", "STAFF", "MEDICAL_RECORDS").contains(role);
            assertThat(json.readTree(detail).path("patientPassport").asText()).as(role).isEqualTo(plain ? passport : "*".repeat(passport.length()));
            assertThat(detail.contains(passport)).as(role).isEqualTo(plain);
            assertThat(search).as(role).contains("\"patientNo\":" + patient).doesNotContain(passport)
                    .doesNotContain(String.format("001300-%07d", 9_000_800 + sequence));
            assertThat(search.contains(String.format("0100000%04d", 8000 + sequence))).as(role).isEqualTo(role.equals("ADMIN"));
        }
        assertThat(jdbc.queryForObject("SELECT patient_passport FROM patient WHERE patient_no = ?", String.class, patient))
                .isNotBlank().doesNotContain(passport);
    }

    @Test
    @DisplayName("여권이 손상된 환자가 섞여도 목록과 검색과 상세가 모두 열리고 여권 칸만 해독 불가이며 다른 병원은 그 환자를 볼 수 없다")
    void damagedPassportDoesNotBreakLists() throws Exception {
        // given
        String passport = "M7755" + (3000 + sequence);
        long healthy = patient(null, passport);
        long damaged = patient(null, "M7766" + (3000 + sequence));
        String broken = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVphYmNkZWZnaGlqa2xtbm9w";
        jdbc.update("UPDATE patient SET patient_passport = ? WHERE patient_no = ?", broken, damaged);

        for (String role : ROLES) {
            // when
            String detail = body(role, HOME, "GET", "/api/patient/" + damaged, 200, null);
            String search = body(role, HOME, "POST", "/api/patient/search?patientName=" + encoded("남도현"), 200, null);
            String list = body(role, HOME, "GET", "/api/patient?page=0&size=1000", 200, null);

            // then
            assertThat(json.readTree(detail).path("patientPassport").asText()).as(role).startsWith("해독 불가");
            assertThat(search).as(role).contains("\"patientNo\":" + healthy).contains("\"patientNo\":" + damaged);
            assertThat(list).as(role).contains("\"patientNo\":" + healthy).contains("\"patientNo\":" + damaged);
            assertThat(detail + search + list).as(role).doesNotContain(broken);
        }
        assertThat(json.readTree(body("STAFF", HOME, "GET", "/api/patient/" + healthy, 200, null)).path("patientPassport").asText()).isEqualTo(passport);
        assertThat(status("STAFF", OTHER, "GET", "/api/patient/" + damaged, null)).isEqualTo(404);
        assertThat(body("STAFF", OTHER, "POST", "/api/patient/search?patientName=" + encoded("남도현"), 200, null)).doesNotContain("\"patientNo\":" + damaged);
        assertThat(jdbc.queryForObject("SELECT patient_passport FROM patient WHERE patient_no = ?", String.class, damaged)).isEqualTo(broken);
    }

    @Test
    @DisplayName("행위코드 통계는 맞는 파일만 들어가고 빈 파일과 제목만 있는 파일과 숫자가 아닌 값은 거절되며 앞 자료가 남는다")
    void wrongProcedureFileKeepsRows() throws Exception {
        // given
        String path = "/api/medical-fee/procedure-code-statistics/import";
        String title = "수가코드,진료년도,요양기관종별,환자수,진료건수\n";
        assertThat(upload("STAFF", path, text(title + "D2420,2023,병원,10,20\n"))).isEqualTo(403);
        assertThat(upload("ADMIN", path, text(title + "D2420,2023,병원,\"1,234\",2345\nD4260,2024,의원,7,\n"))).isEqualTo(200);
        List<String> before = procedureRows();

        // when
        List<Integer> refused = List.of(upload("ADMIN", path, new byte[0]), upload("ADMIN", path, text(title)),
                upload("ADMIN", path, text(title + "D2420,2023,병원,열명,20\n")), upload("ADMIN", path, text(title + "D2420,2023,병원,-3,20\n")),
                upload("ADMIN", path, text(title + "D2420,2023,병원\n")));

        // then
        assertThat(before).containsExactly("D2420|2023|병원|1234|2345", "D4260|2024|의원|7|0");
        assertThat(procedureRows()).isEqualTo(before);
        assertThat(refused).containsOnly(400);
        assertThat(body("DOCTOR", HOME, "GET", "/api/medical-fee/procedure-code-statistics/search?procedureCode=D2420", 200, null)).contains("1234");
    }

    @Test
    @DisplayName("진료과목별 통계와 입원일수 통계도 제목만 있는 파일을 올리면 거절하고 앞 자료를 지우지 않는다")
    void titleOnlyStatisticsFilesKeepRows() throws Exception {
        // given
        String department = "/api/treatment/department-statistics/import";
        String title = "진료년도,시도,진료과목,환자수,진료건수,진료비,급여비\n";
        String departmentRows = "SELECT COUNT(*) FROM treatment_department_statistics";
        String inpatientRows = "SELECT COUNT(*) FROM inpatient_statistics";
        assertThat(upload("ADMIN", department, text(title + "2024,서울,내과,10,20,3000,2000\n"))).isEqualTo(200);
        assertThat(upload("ADMIN", "/api/treatment/inpatient-statistics/import", sheet(true))).isEqualTo(200);
        List<Integer> before = List.of(jdbc.queryForObject(departmentRows, Integer.class), jdbc.queryForObject(inpatientRows, Integer.class));

        // when
        List<Integer> refused = List.of(upload("ADMIN", department, new byte[0]), upload("ADMIN", department, text(title)),
                upload("ADMIN", "/api/treatment/inpatient-statistics/import", sheet(false)));

        // then
        assertThat(jdbc.queryForObject(departmentRows + " WHERE statistics_year = '2024' AND department_name = '내과' AND medical_fee = 3000", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(inpatientRows + " WHERE statistics_year = '2024' AND institution_type = '병원' AND medical_fee = 3000", Integer.class)).isEqualTo(1);
        assertThat(List.of(jdbc.queryForObject(departmentRows, Integer.class), jdbc.queryForObject(inpatientRows, Integer.class))).isEqualTo(before);
        assertThat(refused).containsOnly(400);
    }

    @Test
    @DisplayName("공단 진료실적 파일은 두 모양 모두 칸을 바로 찾아 넣고 다른 파일이 앞 자료를 지우지 않으며 비교할 때 전국과 시도와 합계를 겹쳐 더하지 않는다")
    void publicInpatientFilesKeepEachOther() throws Exception {
        // given
        String path = "/api/treatment/inpatient-statistics/import";
        String unit = "(단위 : 건,일, 천원)";
        byte[] nationalByType = book(List.of(List.of("건강보험대상자 진료실적(시도)"), List.of("", unit),
                List.of("연도", "시도", "진료형태별", "지급건수", "일수", "일수", "진료비", "진료비", "진료비"),
                List.of("연도", "시도", "진료형태별", "지급건수", "내원", "진료", "총진료비", "공단부담", "본인부담"),
                List.of("2018", "전국", "입원", " 17,414 ", " 135,574 ", " 216,521 ", " 40,791 ", " 33,262 ", " 7,528 "),
                List.of("2018", "전국", "외래", " 952,918 ", " 950,239 ", " 1,513,063 ", " 51,504 ", " 36,824 ", " 14,680 ")));
        byte[] seoulByYear = book(List.of(List.of("건강보험대상자 진료실적(시도)"), List.of("", unit),
                List.of("시도", "연도", "지급건수", "일수", "일수", "진료비", "진료비", "진료비"),
                List.of("시도", "연도", "지급건수", "내원", "진료", "총진료비", "공단부담", "본인부담"),
                List.of("서울시", "2018", " 258,121 ", " 184,501 ", " 1,650,489 ", " 13,680 ", " 10,260 ", " 3,420 "),
                List.of("전국", "2018", " 1,434,845 ", " 1,052,294 ", " 8,986,622 ", " 77,658 ", " 58,583 ", " 19,074 ")));

        // when
        List<Integer> accepted = List.of(upload("ADMIN", path, nationalByType), upload("ADMIN", path, seoulByYear), upload("ADMIN", path, nationalByType));
        JsonNode all = call("STAFF", HOME, "GET", "/api/treatment/inpatient-statistics/search?year=2018", 200, null);
        JsonNode inpatient = call("STAFF", HOME, "GET", "/api/treatment/inpatient-statistics/search?year=2018&institutionType=INPATIENT", 200, null);
        JsonNode seoul = call("STAFF", HOME, "GET", "/api/treatment/inpatient-statistics/search?year=2018&regionCode=11", 200, null);

        // then
        assertThat(accepted).containsOnly(200);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', region_name, IFNULL(region_code, '-'), institution_type, visit_days, benefit_days, medical_fee, benefit_fee) "
                + "FROM inpatient_statistics WHERE statistics_year = '2018' ORDER BY region_name, institution_type", String.class)).containsExactlyInAnyOrder(
                "서울시|11|전체|184501|1650489|13680000|10260000", "전국|-|외래|950239|1513063|51504000|36824000",
                "전국|-|입원|135574|216521|40791000|33262000", "전국|-|전체|1052294|8986622|77658000|58583000");
        assertThat(all.findValue("comparison").path("visitDaysDifferenceCount").asLong()).isEqualTo(-1052294L);
        assertThat(all.findValue("comparison").path("medicalFeeDifferenceCount").asLong()).isEqualTo(-77658000L);
        assertThat(inpatient.findValue("comparison").path("visitDaysDifferenceCount").asLong()).isEqualTo(-135574L);
        assertThat(seoul.findValue("comparison").path("visitDaysDifferenceCount").asLong()).isEqualTo(-184501L);
    }

    @Test
    @DisplayName("진료과목별 공공 파일은 입내원일수가 아니라 요양급여비용총액을 진료비로 넣고 다른 연도 파일이 앞 연도를 지우지 않으며 나뉘어 있는 같은 줄은 더한다")
    void publicDepartmentFileUsesRightColumns() throws Exception {
        // given
        String path = "/api/treatment/department-statistics/import";
        java.nio.charset.Charset korean = java.nio.charset.Charset.forName("MS949");
        String title = "진료년도,시도,진료과목,환자수,명세서청구건수,입내원일수,보험자부담금(선별포함),요양급여비용총액(선별포함)\n";

        // when
        int first = upload("ADMIN", path, (title + "2018,서울,내과,2908481,14473952,18226752,4.20485E+12,5.15579E+12\n").getBytes(korean));
        call("STAFF", HOME, "GET", "/api/treatment/department-statistics/search?year=2019&departmentName=" + encoded("일반의"), 200, null);
        int second = upload("ADMIN", path, (title + "2019,서울,일반의,2174,5445,29641,2367410780,3164560120\n2019,경기,한방응급,3,3,3,62970,104770\n2019,경기,한방응급,1,1,1,10260,16960\n").getBytes(korean));
        JsonNode found = call("STAFF", HOME, "GET", "/api/treatment/department-statistics/search?year=2019&departmentName=" + encoded("일반의"), 200, null);
        int wrong = upload("ADMIN", path, "가,나,다\n1,2,3\n".getBytes(korean));

        // then
        assertThat(List.of(first, second, wrong)).containsExactly(200, 200, 400);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', statistics_year, region_code, department_name, patient_count, treatment_count, medical_fee, benefit_fee) "
                + "FROM treatment_department_statistics WHERE statistics_year IN ('2018', '2019') ORDER BY statistics_year, region_code", String.class)).containsExactly(
                "2018|11|내과|2908481|14473952|5155790000000|4204850000000", "2019|11|일반의|2174|5445|3164560120|2367410780", "2019|41|한방응급|4|4|121730|73230");
        assertThat(found.findValue("publicStatistics").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("매달 자동으로 넣을 때 로그인한 사람이 없고 폴더가 상대 경로여도 폴더의 파일을 모두 넣고 같은 줄은 가장 새로운 파일의 값으로 남는다")
    void scheduledImportKeepsNewestValues(@org.junit.jupiter.api.io.TempDir(factory = InsideProject.class) java.nio.file.Path folder) throws Exception {
        // given
        java.nio.file.Path older = folder.resolve("1_건강보험대상자 진료실적(시도).xls");
        java.nio.file.Path newer = folder.resolve("2_건강보험대상자 진료실적(시도).xls");
        List<String> title = List.of("연도", "종별", "지역코드", "지역", "입내원일수", "급여일수", "진료비", "급여비");
        java.nio.file.Files.write(older, book(List.of(title, List.of("2016", "병원", "11", "서울", "10", "9", "3000", "2000"),
                List.of("2015", "병원", "11", "서울", "8", "7", "1000", "500"))));
        java.nio.file.Files.write(newer, book(List.of(title, List.of("2016", "병원", "11", "서울", "20", "19", "6000", "4000"))));
        java.nio.file.Files.setLastModifiedTime(older, java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2026-12-01T00:00:00Z")));
        java.nio.file.Files.setLastModifiedTime(newer, java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2026-12-02T00:00:00Z")));
        var scheduler = new com.sleekydz86.emrclinical.treatment.inpatient.statistics.service.InpatientStatisticsImportScheduler(inpatientImportService);
        org.springframework.test.util.ReflectionTestUtils.setField(scheduler, "directoryPath", java.nio.file.Path.of("").toAbsolutePath().relativize(folder.toAbsolutePath()).toString());
        org.springframework.test.util.ReflectionTestUtils.setField(scheduler, "filePattern", ".*_건강보험대상자 진료실적\\(시도\\)\\.xls");
        org.springframework.test.util.ReflectionTestUtils.setField(scheduler, "processingStrategy", "MERGE_ALL");

        // when
        scheduler.scheduledImport();

        // then
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', statistics_year, visit_days, medical_fee) FROM inpatient_statistics "
                + "WHERE statistics_year IN ('2015', '2016') ORDER BY statistics_year", String.class)).containsExactly("2015|8|1000", "2016|20|6000");
    }

    @Test
    @DisplayName("진료과목 17개 시도의 한 해 자료를 두 번 넣어도 줄이 늘지 않고 약국만 볼 때는 약국 내원일수로 비교한다")
    void wholeYearCanBeReplacedAndPharmacyIsCompared() throws Exception {
        // given
        StringBuilder rows = new StringBuilder("진료년도,시도,진료과목,환자수,진료건수,진료비,급여비\n");
        for (String region : List.of("서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주")) {
            for (int number = 0; number < 45; number++) {
                rows.append("2014,").append(region).append(",과목").append(number).append(",1,2,3,4\n");
            }
        }
        List<String> title = List.of("연도", "시도", "진료형태별", "지급건수", "내원", "진료", "총진료비", "공단부담");
        byte[] pharmacy = book(List.of(title, List.of("2014", "서울시", "약국", "1", "100", "10", "10", "10"), List.of("2014", "전남", "약국", "1", "30", "10", "10", "10")));

        // when
        List<Integer> imported = List.of(upload("ADMIN", "/api/treatment/department-statistics/import", text(rows.toString())),
                upload("ADMIN", "/api/treatment/department-statistics/import", text(rows.toString())),
                upload("ADMIN", "/api/treatment/inpatient-statistics/import", pharmacy));
        JsonNode found = call("STAFF", HOME, "GET", "/api/treatment/inpatient-statistics/search?year=2014&institutionType=" + encoded("약국"), 200, null);

        // then
        assertThat(imported).containsOnly(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM treatment_department_statistics WHERE statistics_year = '2014'", Integer.class)).isEqualTo(765);
        assertThat(found.findValue("comparison").path("visitDaysDifferenceCount").asLong()).isEqualTo(-130L);
    }

    @Test
    @DisplayName("같은 입원일수 파일을 여섯 번 한꺼번에 올려도 모두 성공하고 같은 줄이 겹쳐 쌓이지 않는다")
    void parallelInpatientImportsDoNotDuplicate() throws Exception {
        // given
        List<List<String>> lines = new java.util.ArrayList<>();
        lines.add(List.of("연도", "종별", "지역코드", "지역", "입내원일수", "급여일수", "진료비", "급여비"));
        for (int row = 0; row < 40; row++) {
            lines.add(List.of("2011", "종별" + row, "11", "서울", "10", "9", "3000", "2000"));
        }
        byte[] file = book(lines);
        List<Integer> codes = new java.util.concurrent.CopyOnWriteArrayList<>();
        var ready = new java.util.concurrent.CyclicBarrier(6);

        // when
        for (int round = 0; round < 2; round++) {
            try (var pool = java.util.concurrent.Executors.newFixedThreadPool(6)) {
                for (int i = 0; i < 6; i++) {
                    pool.submit(() -> {
                        ready.await();
                        return codes.add(upload("ADMIN", "/api/treatment/inpatient-statistics/import", file));
                    });
                }
            }
        }

        // then
        assertThat(codes).hasSize(12).containsOnly(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inpatient_statistics WHERE statistics_year = '2011'", Integer.class)).isEqualTo(40);
    }

    static class InsideProject implements org.junit.jupiter.api.io.TempDirFactory {
        @Override
        public java.nio.file.Path createTempDirectory(org.junit.jupiter.api.extension.AnnotatedElementContext element,
                                                      org.junit.jupiter.api.extension.ExtensionContext context) throws java.io.IOException {
            return java.nio.file.Files.createTempDirectory(java.nio.file.Files.createDirectories(java.nio.file.Path.of("build")), "statistics");
        }
    }

    private static byte[] book(List<List<String>> lines) throws Exception {
        try (var book = new org.apache.poi.hssf.usermodel.HSSFWorkbook(); var out = new java.io.ByteArrayOutputStream()) {
            var rows = book.createSheet();
            for (int line = 0; line < lines.size(); line++) {
                var row = rows.createRow(line);
                for (int cell = 0; cell < lines.get(line).size(); cell++) {
                    row.createCell(cell).setCellValue(lines.get(line).get(cell));
                }
            }
            book.write(out);
            return out.toByteArray();
        }
    }

    @Test
    @DisplayName("검진기관은 지역별로 나뉘고 같은 시와 군이 먼저 추천되며 빈 파일을 올려도 지워지지 않는다")
    void checkupInstitutionsFollowRegion() throws Exception {
        // given
        String path = "/api/health-checkup/institutions/import";
        String title = "시도,기관명,종별,주소\n";
        assertThat(upload("ADMIN", path, text(title + "충청북도,가람의원,의원,충청북도 청주시 상당로 1\n충북,나래병원,병원,충북 충주시 중앙로 2\n"
                + "경기도 광주시,다온의원,의원,경기도 광주시 경안로 3\n광주광역시,라온병원,병원,광주광역시 남구 대남대로 4\n"))).isEqualTo(200);
        long chungju = patient("충청북도 충주시 예성로 5");
        long gyeonggi = patient("경기도 광주시 중앙로 6");

        // when
        List<Integer> refused = List.of(upload("STAFF", path, text(title)), upload("ADMIN", path, new byte[0]), upload("ADMIN", path, text(title)));
        JsonNode near = call("DOCTOR", HOME, "GET", "/api/health-checkup/institutions/recommend/" + chungju, 200, null).path("data");
        JsonNode other = call("DOCTOR", HOME, "GET", "/api/health-checkup/institutions/recommend/" + gyeonggi, 200, null).path("data");
        JsonNode region = call("DOCTOR", HOME, "GET", "/api/health-checkup/institutions/region/29", 200, null).path("data");

        // then
        assertThat(refused).containsExactly(403, 400, 400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM health_checkup_institution", Integer.class)).isEqualTo(4);
        assertThat(near.findValuesAsText("institutionName")).containsExactly("나래병원", "가람의원");
        assertThat(other.findValuesAsText("institutionName")).containsExactly("다온의원");
        assertThat(region.findValuesAsText("institutionName")).containsExactly("라온병원");
    }

    @Test
    @DisplayName("공공데이터포털에서 받은 형식 그대로 올려도 검진기관이 지역별로 들어가고 제목이 다른 파일은 거절되어 앞 자료가 남는다")
    void checkupInstitutionsAcceptPublicFiles() throws Exception {
        // given
        String path = "/api/health-checkup/institutions/import";
        java.nio.charset.Charset korean = java.nio.charset.Charset.forName("MS949");
        String title = "순번,검진기관명,병원구분,시도명,시군구명,일반,영유아,구강,위암,대장암,간암,유방암,자궁경부암,폐암\n";
        byte[] checkup = (title + "1,한림대학교한강성심병원,종합병원,서울특별시,영등포구,내원,,,,,,,,\n"
                + "2,\"전주, 온누리의원\",의원,전북특별자치도,전주시 완산구,내원,내원,,내원,,,,,\n"
                + "3,강릉보건지소,보건기관,강원특별자치도,강릉시,,,,,,,,,\n").getBytes(korean);
        byte[] care = java.nio.file.Files.readString(java.nio.file.Path.of("../emr-support/src/main/resources" + CARE_FILE))
                .replace("\uFEFF", "").getBytes(korean);
        long jeonju = patient("전북특별자치도 전주시 덕진구 백제대로 5");

        // when
        int accepted = upload("ADMIN", path, checkup);
        List<String> stored = jdbc.queryForList("SELECT CONCAT_WS('|', region_code, sido, sigungu, institution_type, institution_name, address) "
                + "FROM health_checkup_institution ORDER BY institution_id", String.class);
        JsonNode near = call("DOCTOR", HOME, "GET", "/api/health-checkup/institutions/recommend/" + jeonju, 200, null).path("data");
        int unknown = upload("ADMIN", path, text("번호,이름,비고,기타\n1,가람의원,의원,서울\n"));
        long kept = jdbc.queryForObject("SELECT COUNT(*) FROM health_checkup_institution", Long.class);
        int careAccepted = upload("ADMIN", path, care);

        // then
        assertThat(accepted).isEqualTo(200);
        assertThat(stored).containsExactly("11|서울|영등포구|종합병원|한림대학교한강성심병원|서울특별시 영등포구",
                "45|전북|전주시 완산구|의원|전주, 온누리의원|전북특별자치도 전주시 완산구",
                "42|강원|강릉시|보건기관|강릉보건지소|강원특별자치도 강릉시");
        assertThat(near.findValuesAsText("institutionName")).containsExactly("전주, 온누리의원");
        assertThat(List.of(unknown, careAccepted)).containsExactly(400, 200);
        assertThat(kept).isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM health_checkup_institution", Long.class)).isEqualTo(1103L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM health_checkup_institution WHERE region_code IS NULL OR sido = ''", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT region_code FROM health_checkup_institution WHERE institution_name = '가제트병원'", String.class)).isEqualTo("29");
    }

    @Test
    @DisplayName("1MB 가 넘는 자료도 20MB 까지는 올라가고 더 크면 서버 오류가 아니라 413 과 안내로 거절한다")
    void uploadLimitFollowsDocumentPolicy() throws Exception {
        // given
        String path = "/api/health-checkup/institutions/import";
        String title = "시도,기관명,종별,주소,비고\n";
        byte[] allowed = text(title + "제주특별자치도,한라의원,의원,제주특별자치도 제주시 연삼로 1," + "가".repeat(700_000) + "\n");
        byte[] tooLarge = new byte[20 * 1024 * 1024 + 1];

        // when
        int accepted = upload("ADMIN", path, allowed);
        int refused = upload("ADMIN", path, tooLarge);

        // then
        assertThat(allowed.length).isGreaterThan(2 * 1024 * 1024);
        assertThat(List.of(accepted, refused)).containsExactly(200, 413);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM health_checkup_institution", Long.class)).isEqualTo(1L);
    }

    @Test
    @DisplayName("검진기관 자료를 다시 넣으면 앞서 찾아 본 검색에도 새 자료가 바로 나온다")
    void searchShowsNewCheckupInstitutions() throws Exception {
        // given
        String path = "/api/health-checkup/institutions/import";
        String search = "/api/health-checkup/institutions/search?sido=" + encoded("제주") + "&page=0&size=20";
        assertThat(upload("ADMIN", path, text("시도,기관명,종별,주소\n제주특별자치도,한라의원,의원,제주특별자치도 제주시 연삼로 1\n"))).isEqualTo(200);
        String before = body("DOCTOR", HOME, "GET", search, 200, null);

        // when
        assertThat(upload("ADMIN", path, text("시도,기관명,종별,주소\n제주특별자치도,성산병원,병원,제주특별자치도 서귀포시 일주로 2\n"))).isEqualTo(200);
        String after = body("DOCTOR", HOME, "GET", search, 200, null);
        String again = body("DOCTOR", HOME, "GET", search, 200, null);

        // then
        assertThat(before).contains("한라의원").doesNotContain("성산병원");
        assertThat(after).contains("성산병원").doesNotContain("한라의원");
        assertThat(again).isEqualTo(after);
    }

    @Test
    @DisplayName("장비 연동 키와 비밀값은 DB 에 암호로 남고 응답에 없으며 다른 병원은 볼 수 없고 너무 길면 거절된다")
    void integrationSecretsAreEncrypted() throws Exception {
        // given
        long equipment = equipment("혈압 측정기");
        String key = "key-" + "a".repeat(337);

        // when
        String created = body("ADMIN", HOME, "POST", "/api/equipment/integration/register", 201, integration(equipment, key, "secret-7788"));
        long id = json.readTree(created).path("data").path("integrationId").asLong();
        String read = body("STAFF", HOME, "GET", "/api/equipment/integration/" + id, 200, null);
        call("ADMIN", OTHER, "GET", "/api/equipment/integration/" + id, 404, null);
        call("STAFF", HOME, "POST", "/api/equipment/integration/register", 403, integration(equipment, "k", "s"));
        call("ADMIN", HOME, "POST", "/api/equipment/integration/register", 400, integration(equipment("체온 측정기"), key + "a", "s"));
        call("ADMIN", HOME, "POST", "/api/equipment/integration/" + id + "/status?status=INACTIVE", 200, null);

        // then
        assertThat(created + read).doesNotContain(key).doesNotContain("secret-7788").doesNotContain("enc1:");
        Map<String, Object> row = jdbc.queryForMap("SELECT api_key, api_secret, integration_status FROM equipment_integration WHERE integration_id = ?", id);
        assertThat(row.get("integration_status")).isEqualTo("INACTIVE");
        assertThat((String) row.get("api_key")).startsWith("enc1:").doesNotContain("aaaaaaaaaa").hasSizeLessThanOrEqualTo(500);
        assertThat((String) row.get("api_secret")).startsWith("enc1:").doesNotContain("7788");
        assertThat(secrets.convertToEntityAttribute((String) row.get("api_key"))).isEqualTo(key);
        List<com.sleekydz86.core.security.keycheck.EncryptedColumn> checked = keyProbe.encryptedColumns().stream()
                .filter(column -> column.table().equals("equipment_integration")).toList();
        assertThat(checked).extracting("column").containsExactlyInAnyOrder("api_key", "api_secret");
        for (com.sleekydz86.core.security.keycheck.EncryptedColumn column : checked) {
            assertThat(keyProbe.readCiphertexts(column, null, 500)).isNotEmpty()
                    .allSatisfy(found -> assertThat(encryptionService.tryDecrypt((String) found[1])).isPresent());
        }
        assertThat(secrets.convertToEntityAttribute((String) row.get("api_secret"))).isEqualTo("secret-7788");
    }

    @Test
    @DisplayName("평문으로 남은 장비 연동 비밀값은 이관하면 암호로 바뀌고 두 번 돌려도 그대로이며 백업 확인이 없거나 너무 긴 값이 있으면 하나도 바뀌지 않는다")
    void plainIntegrationSecretsAreMigrated() throws Exception {
        // given
        long first = plainIntegration("산소 측정기", "plain-key-1", "plain-secret-1");
        long second = plainIntegration("맥박 측정기", "b".repeat(400), null);

        // when
        Throwable noBackup = org.assertj.core.api.Assertions.catchThrowable(() -> migration(false).migrate());
        Throwable tooLong = org.assertj.core.api.Assertions.catchThrowable(() -> migration(true).migrate());
        String untouched = secretOf(first);
        call("ADMIN", HOME, "POST", "/api/equipment/integration/" + second + "/status?status=TESTING", 200, null);
        String longAfterStatus = secretOf(second);
        jdbc.update("UPDATE equipment_integration SET api_key = 'plain-key-2' WHERE integration_id = ?", second);
        call("STAFF", HOME, "GET", "/api/equipment/integration/" + first, 200, null);
        int moved = migration(true).migrate();
        String stored = secretOf(first);
        int again = migration(true).migrate();

        // then
        assertThat(noBackup).isInstanceOf(IllegalStateException.class);
        assertThat(tooLong).isInstanceOf(IllegalStateException.class).hasMessageContaining("연동번호=" + second).hasMessageNotContaining("bbbb");
        assertThat(untouched).isEqualTo("plain-key-1|plain-secret-1");
        assertThat(longAfterStatus).isEqualTo("b".repeat(400));
        assertThat(moved).isEqualTo(2);
        assertThat(again).isZero();
        assertThat(stored).startsWith("enc1:").doesNotContain("plain").isEqualTo(secretOf(first));
        assertThat(secrets.convertToEntityAttribute(stored.split("\\|")[1])).isEqualTo("plain-secret-1");
        assertThat(jdbc.queryForObject("SELECT api_secret IS NULL FROM equipment_integration WHERE integration_id = ?", Boolean.class, second)).isTrue();
        call("STAFF", HOME, "GET", "/api/equipment/integration/" + first, 200, null);
    }

    @Test
    @DisplayName("장비 연동은 그 병원만 보고 바꾸며 다른 병원 관리자는 번호를 알아도 조회와 등록과 상태 변경을 못 하고 잘못 적은 등록은 저장되지 않는다")
    void integrationStaysInItsHospital() throws Exception {
        // given
        long equipment = equipment("심전도 측정기");
        long spare = equipment("초음파 측정기");
        String register = "/api/equipment/integration/register";
        long id = call("ADMIN", HOME, "POST", register, 201, integration(equipment, "key-1", "secret-1")).path("data").path("integrationId").asLong();
        String byEquipment = "/api/equipment/integration/equipment/" + equipment;
        String status = "/api/equipment/integration/" + id + "/status?status=";

        // when
        List<Integer> other = List.of(status("ADMIN", OTHER, "GET", "/api/equipment/integration/" + id, null),
                status("ADMIN", OTHER, "GET", byEquipment, null),
                status("ADMIN", OTHER, "POST", status + "INACTIVE", null),
                status("ADMIN", OTHER, "POST", register, integration(spare, "key-2", "secret-2")));
        JsonNode otherType = call("ADMIN", OTHER, "GET", "/api/equipment/integration/type/HIS", 200, null).path("data");
        JsonNode otherProtocol = call("ADMIN", OTHER, "GET", "/api/equipment/integration/protocol/REST", 200, null).path("data");
        String untouched = jdbc.queryForObject("SELECT integration_status FROM equipment_integration WHERE integration_id = ?", String.class, id);
        int again = status("ADMIN", HOME, "POST", register, integration(equipment, "key-3", "secret-3"));
        JsonNode empty = call("ADMIN", HOME, "POST", register, 400, Map.of("equipmentId", spare));
        int longAddress = status("ADMIN", HOME, "POST", register, Map.of("equipmentId", spare, "integrationType", "HIS",
                "integrationProtocol", "REST", "hisEndpointUrl", "a".repeat(501)));
        int unknownStatus = status("ADMIN", HOME, "POST", status + "BROKEN", null);
        int desk = status("STAFF", HOME, "POST", status + "INACTIVE", null);
        JsonNode changed = call("ADMIN", HOME, "POST", status + "INACTIVE", 200, null).path("data");
        JsonNode read = call("NURSE", HOME, "GET", byEquipment, 200, null).path("data");

        // then
        assertThat(other).containsOnly(404);
        assertThat(otherType.findValues("integrationId")).noneMatch(found -> found.asLong() == id);
        assertThat(otherProtocol.findValues("integrationId")).noneMatch(found -> found.asLong() == id);
        assertThat(untouched).isEqualTo("ACTIVE");
        assertThat(List.of(again, longAddress, unknownStatus)).containsOnly(400);
        assertThat(empty.path("details").has("integrationType")).isTrue();
        assertThat(desk).isEqualTo(403);
        assertThat(changed.path("integrationStatus").asText()).isEqualTo("INACTIVE");
        assertThat(read.path("integrationId").asLong()).isEqualTo(id);
        assertThat(read.path("integrationStatus").asText()).isEqualTo("INACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment_integration WHERE equipment_id IN (?, ?)", Integer.class, equipment, spare)).isEqualTo(1);
    }

    @Test
    @DisplayName("의약품 정보 서비스에 연결하지 못하면 결과가 없다고 하지 않고 503 으로 알리며 행정처분은 약사도 보고 간호사는 못 본다")
    void drugServiceOutageIsNotAnEmptyResult() throws Exception {
        // given
        String actions = "/api/prescription/drug-admin-action/item/200000001";

        // when
        List<JsonNode> refused = new java.util.ArrayList<>();
        for (String role : List.of("PHARMACIST", "DOCTOR", "STAFF", "ADMIN")) {
            refused.add(call(role, HOME, "GET", actions, 503, null));
        }
        refused.add(call("PHARMACIST", HOME, "GET", "/api/prescription/drug-info/search?itemName=" + encoded("타이레놀"), 503, null));
        List<Integer> denied = List.of(status("NURSE", HOME, "GET", actions, null), status("MEDICAL_RECORDS", HOME, "GET", actions, null));

        // then
        assertThat(refused).extracting(reply -> reply.path("errorCode").asText()).containsOnly("DRUG_API_UNAVAILABLE");
        assertThat(denied).containsOnly(403);
    }

    @Test
    @DisplayName("병용금기는 자료가 없으면 확인할 수 없다고 답하고 있으면 짝의 앞뒤 어느 쪽 이름으로도 찾으며 의사와 간호사와 약사만 본다")
    void contraindicationsCanBeSearched() throws Exception {
        // given
        String path = "/api/prescription/dur/contraindications";
        String search = path + "?keyword=";
        String check = path + "/check?itemSeq=200000001&itemSeq=200000002&itemSeq=200000003";
        JsonNode notLoaded = call("PHARMACIST", HOME, "GET", search + encoded("가나정"), 200, null);
        JsonNode unavailable = call("PHARMACIST", HOME, "GET", check, 200, null);
        jdbc.update("INSERT INTO dur_contraindication (product_code_a, product_code_b, product_code_a_raw, product_code_b_raw, product_name_a, "
                + "product_name_b, notice_no, applied_date, reason) VALUES ('064210010', '064210020', '64210010', '64210020', '가나정10밀리그램', "
                + "'다라캡슐100%', '20200001', '2020-01-01', '심장 박동 이상')");
        jdbc.update("INSERT INTO drug_code_mapping (item_seq, product_code) VALUES ('200000001', '064210010'), ('200000002', '064210020')");

        // when
        List<JsonNode> found = new java.util.ArrayList<>();
        for (String word : List.of("가나정", "다라캡슐", "64210020", "100%")) {
            found.add(call("NURSE", OTHER, "GET", search + encoded(word), 200, null));
        }
        JsonNode nothing = call("DOCTOR", HOME, "GET", search + encoded("없는약"), 200, null);
        JsonNode wildcard = call("DOCTOR", HOME, "GET", search + encoded("%%"), 200, null);
        JsonNode pairs = call("DOCTOR", HOME, "GET", check, 200, null);
        List<Integer> denied = List.of(status("STAFF", HOME, "GET", search + encoded("가나정"), null),
                status("MEDICAL_RECORDS", HOME, "GET", check, null));
        List<Integer> wrong = List.of(status("DOCTOR", HOME, "GET", search + encoded("가"), null),
                status("DOCTOR", HOME, "GET", search + encoded("가나정") + "&size=101", null),
                status("DOCTOR", HOME, "GET", path + "/check?itemSeq=200000001&itemSeq=200000001", null));

        // then
        assertThat(notLoaded.path("dataLoaded").asBoolean(true)).isFalse();
        assertThat(unavailable.path("status").asText()).isEqualTo("UNAVAILABLE");
        assertThat(found).allSatisfy(reply -> assertThat(reply.path("content").findValuesAsText("noticeNo")).containsExactly("20200001"));
        assertThat(List.of(nothing, wildcard)).allSatisfy(reply -> {
            assertThat(reply.path("dataLoaded").asBoolean()).isTrue();
            assertThat(reply.path("content")).isEmpty();
        });
        assertThat(pairs.path("status").asText()).isEqualTo("CHECKED");
        assertThat(pairs.path("notices")).hasSize(1);
        assertThat(pairs.path("unverifiedDrugCodes").findValuesAsText("")).isEmpty();
        assertThat(pairs.path("unverifiedDrugCodes").toString()).contains("200000003").doesNotContain("200000001");
        assertThat(denied).containsOnly(403);
        assertThat(wrong).containsOnly(400);
    }

    private com.sleekydz86.support.equipment.integration.service.EquipmentIntegrationEncryptionRunner migration(boolean backup) {
        return new com.sleekydz86.support.equipment.integration.service.EquipmentIntegrationEncryptionRunner(
                entityManager, encryptionService, transactionManager, backup);
    }

    private long plainIntegration(String name, String key, String secret) throws Exception {
        long equipment = equipment(name);
        jdbc.update("INSERT INTO equipment_integration (intt_cd, api_key, api_secret, integration_protocol, integration_status, integration_type, equipment_id) "
                + "VALUES (?, ?, ?, 'REST', 'ACTIVE', 'HIS', ?)", HOME, key, secret, equipment);
        return jdbc.queryForObject("SELECT integration_id FROM equipment_integration WHERE equipment_id = ?", Long.class, equipment);
    }

    private String secretOf(long id) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', api_key, api_secret) FROM equipment_integration WHERE integration_id = ?", String.class, id);
    }

    private static Map<String, Object> integration(long equipment, String key, String secret) {
        return Map.of("equipmentId", equipment, "integrationType", "HIS", "integrationProtocol", "REST", "apiKey", key, "apiSecret", secret);
    }

    @Test
    @DisplayName("환자를 등록하고 조회하고 잘못된 값을 보내는 동안 실제로 출력된 로그에 번호와 연락처와 이메일과 SQL 이 없다")
    void logsHaveNoPersonalData(CapturedOutput output) throws Exception {
        // given
        long patient = patient("서울시 강남구 테헤란로 123");
        String number = String.format("001300-%07d", 9_000_800 + sequence);
        String phone = String.format("010-0000-%04d", 8000 + sequence);
        String mail = "gap" + sequence + "@example.com";

        // when
        call("STAFF", HOME, "GET", "/api/patient/" + patient, 200, null);
        status("STAFF", HOME, "POST", "/api/patient/register", Map.of("patientName", "남도현", "patientRrn", number, "patientGender", "F",
                "patientBirth", "1988-02-02", "patientEmail", mail, "patientTel", phone, "patientForeign", "N"));
        int unreadable = status("STAFF", HOME, "POST", "/api/patient/register", Map.of("patientName", "남도현", "patientBirth", number.replace("-", "")));
        int mismatched = status("STAFF", HOME, "GET", "/api/patient/" + mail, null);
        org.slf4j.LoggerFactory.getLogger(ReferenceDataHttpMySqlTest.class).warn("로그 확인 시작 {} {} {} {} 로그 확인 끝", number, phone, phone.replace("-", ""), mail);

        // then
        assertThat(List.of(unreadable, mismatched)).containsOnly(400);
        assertThat(output.getAll()).contains("로그 확인 시작").contains("로그 확인 끝");
        assertThat(output.getAll()).doesNotContain(number).doesNotContain(number.replace("-", "")).doesNotContain(mail)
                .doesNotContain(phone).doesNotContain(phone.replace("-", ""));
        assertThat(output.getAll()).doesNotContain("Hibernate:");
    }

    @Test
    @DisplayName("같은 날 두 병원이 휴진을 등록해도 서로 보이지 않고 DB 에는 병원 코드가 응답에는 병원 이름이 들어간다")
    void hospitalClosureStaysInItsHospital() throws Exception {
        // given
        String date = java.time.LocalDate.now().plusYears(1).withDayOfYear(40).toString();
        String day = "/api/holiday/day/" + date.replace("-", "");

        // when
        JsonNode home = call("STAFF", HOME, "POST", "/api/holiday", 201, holiday(date, false, "시설 점검")).path("data");
        JsonNode other = call("STAFF", OTHER, "POST", "/api/holiday", 201, holiday(date, false, "내부 공사")).path("data");
        int again = status("STAFF", HOME, "POST", "/api/holiday", holiday(date, false, "시설 점검"));
        JsonNode homeList = call("NURSE", HOME, "GET", day, 200, null).path("data");
        JsonNode otherList = call("NURSE", OTHER, "GET", day, 200, null).path("data");

        // then
        assertThat(again).isEqualTo(409);
        assertThat(homeList.findValuesAsText("holidayReason")).containsExactly("시설 점검");
        assertThat(homeList.findValuesAsText("institutionName")).containsExactly("한빛병원" + HOME);
        assertThat(otherList.findValuesAsText("holidayReason")).containsExactly("내부 공사");
        assertThat(otherList.findValuesAsText("institutionName")).containsExactly("한빛병원" + OTHER);
        assertThat(holidayRow(home.path("id").asLong())).isEqualTo(HOME + "|" + date + "|시설 점검");
        assertThat(holidayRow(other.path("id").asLong())).isEqualTo(OTHER + "|" + date + "|내부 공사");
    }

    @Test
    @DisplayName("다른 병원의 휴진은 원무도 관리자도 고치거나 지울 수 없고 값이 그대로 남는다")
    void otherHospitalClosureCannotBeChanged() throws Exception {
        // given
        String date = java.time.LocalDate.now().plusYears(1).withDayOfYear(41).toString();
        long id = call("STAFF", HOME, "POST", "/api/holiday", 201, holiday(date, false, "시설 점검")).path("data").path("id").asLong();
        String created = jdbc.queryForObject("SELECT created_date FROM holiday WHERE id = ?", String.class, id);

        // when
        List<Integer> refused = List.of(
                status("STAFF", OTHER, "PUT", "/api/holiday/" + id, Map.of("holidayReason", "변경")),
                status("STAFF", OTHER, "DELETE", "/api/holiday/" + id, null),
                status("ADMIN", OTHER, "PUT", "/api/holiday/" + id, Map.of("holidayReason", "변경")),
                status("ADMIN", OTHER, "DELETE", "/api/holiday/" + id, null));
        String untouched = holidayRow(id);
        JsonNode changed = call("STAFF", HOME, "PUT", "/api/holiday/" + id, 200, Map.of("holidayReason", "승강기 점검")).path("data");
        String after = holidayRow(id);
        String createdAfter = jdbc.queryForObject("SELECT created_date FROM holiday WHERE id = ?", String.class, id);
        int removed = status("STAFF", HOME, "DELETE", "/api/holiday/" + id, null);

        // then
        assertThat(refused).containsExactly(404, 404, 404, 404);
        assertThat(untouched).isEqualTo(HOME + "|" + date + "|시설 점검");
        assertThat(changed.path("holidayReason").asText()).isEqualTo("승강기 점검");
        assertThat(after).isEqualTo(HOME + "|" + date + "|승강기 점검");
        assertThat(createdAfter).isEqualTo(created);
        assertThat(removed).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM holiday WHERE id = ?", Integer.class, id)).isZero();
    }

    @Test
    @DisplayName("공휴일은 관리자만 바꾸고 병원 코드 없이 저장되어 모든 병원에 공통으로 보인다")
    void nationalHolidayIsShared() throws Exception {
        // given
        String date = java.time.LocalDate.now().plusYears(1).withDayOfYear(42).toString();
        String day = "/api/holiday/day/" + date.replace("-", "");

        // when
        int staff = status("STAFF", HOME, "POST", "/api/holiday", holiday(date, true, "임시 공휴일"));
        long id = call("ADMIN", HOME, "POST", "/api/holiday", 201, holiday(date, true, "임시 공휴일")).path("data").path("id").asLong();
        int again = status("ADMIN", OTHER, "POST", "/api/holiday", holiday(date, true, "임시 공휴일"));
        call("STAFF", OTHER, "POST", "/api/holiday", 201, holiday(date, false, "내부 공사"));
        List<Integer> refused = List.of(status("STAFF", HOME, "PUT", "/api/holiday/" + id, Map.of("holidayReason", "변경")),
                status("STAFF", HOME, "DELETE", "/api/holiday/" + id, null),
                status("ADMIN", HOME, "PUT", "/api/holiday/" + id, Map.of("holidayNational", false)));
        JsonNode home = call("DOCTOR", HOME, "GET", day, 200, null).path("data");
        JsonNode other = call("DOCTOR", OTHER, "GET", day, 200, null).path("data");

        // then
        assertThat(List.of(staff, again)).containsExactly(403, 409);
        assertThat(refused).containsExactly(403, 403, 400);
        assertThat(holidayRow(id)).isEqualTo("없음|" + date + "|임시 공휴일");
        assertThat(home.findValuesAsText("institutionName")).containsExactly("공통");
        assertThat(other.findValuesAsText("institutionName")).containsExactly("공통", "한빛병원" + OTHER);
    }

    @Test
    @DisplayName("휴일의 빠진 값과 지난 날짜와 없는 날짜와 없는 번호는 서버 오류가 아니라 이유가 있는 응답이다")
    void wrongHolidayInputIsRejected() throws Exception {
        // given
        String date = java.time.LocalDate.now().plusYears(1).withDayOfYear(43).toString();
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM holiday", Integer.class);

        // when
        List<Integer> shown = List.of(
                status("STAFF", HOME, "POST", "/api/holiday", Map.of("holidayNational", false)),
                status("STAFF", HOME, "POST", "/api/holiday", Map.of("holidayDate", date)),
                status("STAFF", HOME, "POST", "/api/holiday", holiday("2020-01-01", false, "시설 점검")),
                status("STAFF", HOME, "GET", "/api/holiday/day/20271399", null),
                status("STAFF", HOME, "PUT", "/api/holiday/999999", Map.of("holidayReason", "변경")),
                status("STAFF", HOME, "DELETE", "/api/holiday/999999", null),
                status("DOCTOR", HOME, "POST", "/api/holiday", holiday(date, false, "시설 점검")));

        // then
        assertThat(shown).containsExactly(400, 400, 400, 400, 404, 404, 403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM holiday", Integer.class)).isEqualTo(before);
    }

    @Test
    @DisplayName("옛 구조의 휴일 표에 업그레이드를 두 번 실행해도 행이 그대로이고 병원마다 하루에 하나로 바뀐다")
    void holidayUpgradeKeepsRows() throws Exception {
        // given
        jdbc.update("DELETE FROM holiday");
        jdbc.execute("ALTER TABLE holiday DROP INDEX uk_holiday_owner, ADD UNIQUE INDEX UKiisa3bs26eq2s7u0w4banjopt (holiday_date), "
                + "ADD UNIQUE INDEX old_holiday_date (holiday_date)");
        jdbc.update("INSERT INTO holiday (holiday_date, holiday_national, holiday_reason, intt_cd) VALUES "
                + "('2028-01-01', 1, '신정', 'T001'), ('2028-01-02', 0, '시설 점검', 'T001'), ('2028-01-03', 0, '내부 공사', NULL)");
        String rows = "SELECT CONCAT_WS('|', holiday_date, holiday_reason, COALESCE(intt_cd, '없음')) FROM holiday ORDER BY holiday_date, id";

        // when
        for (int run = 0; run < 2; run++) {
            try (Connection connection = MYSQL.adminConnection()) {
                ScriptUtils.executeSqlScript(connection, new EncodedResource(
                        new FileSystemResource(MigrationSql.upgrade("split_holiday_by_institution")), StandardCharsets.UTF_8));
            }
        }
        List<String> upgraded = jdbc.queryForList(rows, String.class);
        List<String> unique = jdbc.queryForList("SELECT DISTINCT index_name FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = 'holiday' AND non_unique = 0 AND index_name <> 'PRIMARY'", String.class);
        jdbc.update("INSERT INTO holiday (holiday_date, holiday_national, intt_cd) VALUES ('2028-01-02', 0, 'T002')");

        // then
        assertThat(upgraded).containsExactly("2028-01-01|신정|없음", "2028-01-02|시설 점검|T001", "2028-01-03|내부 공사|없음");
        assertThat(unique).containsExactly("uk_holiday_owner");
        for (String values : List.of("('2028-01-02', 0, 'T002')", "('2028-01-01', 1, NULL)")) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                            "INSERT INTO holiday (holiday_date, holiday_national, intt_cd) VALUES " + values))
                    .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        }
        jdbc.update("DELETE FROM holiday");
    }

    @Test
    @DisplayName("의사 일정은 시각이 거꾸로이거나 빠지면 400 이고 고친 값과 지운 결과가 DB 에 남으며 다른 병원은 손대지 못한다")
    void doctorScheduleCanBeChangedAndRemoved() throws Exception {
        // given
        long patient = patient(null);
        long doctor = idOf("DOCTOR", HOME);
        Map<String, Object> request = Map.of("patientNo", patient, "userId", doctor,
                "doctorTreatmentStart", "2028-03-02 09:00", "doctorTreatmentEnd", "2028-03-02 09:30");
        long id = call("STAFF", HOME, "POST", "/api/schedule/register", 201, request).path("data").path("doctorTreatmentId").asLong();
        String row = "SELECT CONCAT_WS('|', intt_cd, doctor_treatment_starttime, doctor_treatment_endtime, created_date) FROM doctor_treatment WHERE doctor_treatment_id = ?";
        String before = jdbc.queryForObject(row, String.class, id);

        // when
        List<Integer> refused = List.of(
                status("STAFF", HOME, "POST", "/api/schedule/register", Map.of("patientNo", patient, "userId", doctor,
                        "doctorTreatmentStart", "2028-03-02 10:00", "doctorTreatmentEnd", "2028-03-02 09:30")),
                status("STAFF", HOME, "POST", "/api/schedule/register", Map.of("patientNo", patient, "userId", doctor)),
                status("STAFF", HOME, "PUT", "/api/schedule/" + id, Map.of("doctorTreatmentEnd", "2028-03-02 08:00")),
                status("STAFF", OTHER, "PUT", "/api/schedule/" + id, Map.of("doctorTreatmentEnd", "2028-03-02 11:00")),
                status("STAFF", OTHER, "DELETE", "/api/schedule/" + id, null));
        String untouched = jdbc.queryForObject(row, String.class, id);
        call("STAFF", HOME, "PUT", "/api/schedule/" + id, 200, Map.of("doctorTreatmentEnd", "2028-03-02 10:00"));
        String after = jdbc.queryForObject(row, String.class, id);
        call("STAFF", HOME, "DELETE", "/api/schedule/" + id, 200, null);

        // then
        assertThat(refused).containsExactly(400, 400, 400, 404, 404);
        assertThat(untouched).isEqualTo(before);
        assertThat(after).isEqualTo(before.replace("09:30:00", "10:00:00"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM doctor_treatment WHERE doctor_treatment_id = ?", Integer.class, id)).isZero();
    }

    @ParameterizedTest(name = "{0} {1} 단건={2} 목록={3}")
    @CsvSource({
            "STAFF,Patient,200,200", "PHARMACIST,Patient,200,200", "MEDICAL_RECORDS,Patient,200,200",
            "STAFF,Encounter,404,403", "PHARMACIST,Encounter,403,403", "DOCTOR,Encounter,404,200", "MEDICAL_RECORDS,Encounter,403,403",
            "STAFF,Observation,403,403", "MEDICAL_RECORDS,Observation,404,200", "PHARMACIST,Observation,403,403",
            "STAFF,Condition,404,200", "PHARMACIST,Condition,403,403", "NURSE,Condition,404,200",
            "STAFF,MedicationRequest,403,403", "PHARMACIST,MedicationRequest,404,200", "MEDICAL_RECORDS,MedicationRequest,403,403",
            "PHARMACIST,Practitioner,404,403", "DOCTOR,Practitioner,404,200",
            "ADMIN,MedicationRequest,404,200", "ADMIN,Observation,404,200"
    })
    @DisplayName("FHIR 조회는 일반 화면과 같은 역할만 되고 자료를 준 조회만 기록이 남는다")
    void fhirFollowsRoleAndLeavesRecord(String role, String resource, int single, int list) throws Exception {
        // given
        long patient = patient(null);
        String target = resource.equals("Patient") ? "/fhir/Patient/" + patient : "/fhir/" + resource + "/999999";
        String search = resource.equals("Patient") ? "/fhir/Patient?name=" + encoded("남도현") : "/fhir/" + resource + "?subject=Patient/" + patient;
        String count = "SELECT COUNT(*) FROM audit_log WHERE action_type = 'READ' AND user_id = ? AND entity_type <> 'Permission'";
        long reader = idOf(role, HOME);
        int before = jdbc.queryForObject(count, Integer.class, reader);

        // when
        List<Integer> shown = List.of(status(role, HOME, "GET", target, null), status(role, HOME, "GET", search, null));
        int recorded = jdbc.queryForObject(count, Integer.class, reader) - before;

        // then
        assertThat(shown).containsExactly(single, list);
        assertThat(recorded).isEqualTo((single == 200 ? 1 : 0) + (list == 200 ? 1 : 0));
    }

    @Test
    @DisplayName("진료와 검사와 진단과 처방이 있는 환자를 FHIR 로 하나씩 읽으면 같은 환자를 가리키고 읽은 만큼 기록이 남으며 다른 병원에는 없다")
    void fhirReadsSavedRecords() throws Exception {
        // given
        long patient = patient(null);
        long doctor = idOf("DOCTOR", HOME);
        long treatment = added("INSERT INTO treatments (intt_cd, treatment_date, treatment_status, treatment_type, patient_no, treatment_doc) "
                + "VALUES ('T001', '2026-12-01 09:30:00', 'COMPLETED', 'OUTPATIENT', ?, ?)", patient, doctor);
        long examination = added("INSERT INTO examination (intt_cd, examination_location, examination_name, examination_price, examination_type) "
                + "VALUES ('T001', '2층 검사실', '혈색소', 5000, '혈액')");
        long result = added("INSERT INTO examination_result (intt_cd, examination_date, examination_normal, examination_result, examination_id, patient_no, treatment_id) "
                + "VALUES ('T001', '2026-12-01', 1, '13.2', ?, ?, ?)", examination, patient, treatment);
        long code = added("INSERT INTO kcd_code (active, code, name_korean) VALUES (1, 'J00', '급성 비인두염')");
        long certificate = added("INSERT INTO diagnosis_certificate (intt_cd, certificate_number, diagnosis_date, diagnosis_name, issued_at, status, doctor_id, kcd_code_id, patient_id) "
                + "VALUES ('T001', 'DC-20261201-7001', '2026-12-01', '급성 비인두염', '2026-12-01 10:00:00', 'ISSUED', ?, ?, ?)", doctor, code, patient);
        long prescription = added("INSERT INTO prescription (intt_cd, prescription_date, prescription_status, prescription_type, patient_no, prescription_doc, treatment_id) "
                + "VALUES ('T001', '2026-12-01 09:50:00', 'PRESCRIBED', 'OUTPATIENT', ?, ?, ?)", patient, doctor, treatment);
        long item = added("INSERT INTO prescription_item (intt_cd, days, dosage, dose, drug_code, drug_name, frequency, total_quantity, unit, prescription_id) "
                + "VALUES ('T001', 3, '식후 30분', '1', '640000100', '타이레놀정', 3, 9, '정', ?)", prescription);
        List<String> problems = new java.util.ArrayList<>();
        ca.uhn.fhir.validation.FhirValidator standard = standardValidator();
        Map<String, Long> targets = new java.util.LinkedHashMap<>();
        targets.put("Encounter", treatment);
        targets.put("Observation", result);
        targets.put("Condition", certificate);
        targets.put("MedicationRequest", item);
        long last = jdbc.queryForObject("SELECT MAX(id) FROM audit_log", Long.class);

        for (Map.Entry<String, Long> target : targets.entrySet()) {
            // when
            String path = "/fhir/" + target.getKey();
            JsonNode one = call("DOCTOR", HOME, "GET", path + "/" + target.getValue(), 200, null);
            JsonNode many = call("DOCTOR", HOME, "GET", path + "?subject=Patient/" + patient, 200, null);
            int hidden = status("DOCTOR", OTHER, "GET", path + "/" + target.getValue(), null);

            // then
            assertThat(one.path("resourceType").asText()).isEqualTo(target.getKey());
            assertThat(one.path("id").asText()).isEqualTo(String.valueOf(target.getValue()));
            assertThat(one.path("subject").path("reference").asText()).isEqualTo("Patient/" + patient);
            assertThat(many.path("entry").size()).isEqualTo(1);
            assertThat(many.path("entry").get(0).path("resource").path("id").asText()).isEqualTo(String.valueOf(target.getValue()));
            assertThat(hidden).isEqualTo(404);
            problems.addAll(problems(standard, one));
            problems.addAll(problems(standard, many));
        }
        JsonNode practitioner = call("DOCTOR", HOME, "GET", "/fhir/Practitioner/" + doctor, 200, null);
        problems.addAll(problems(standard, practitioner));
        assertThat(practitioner.path("id").asText()).isEqualTo(String.valueOf(doctor));
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', entity_type, entity_id) FROM audit_log WHERE id > ? AND action_type = 'READ' AND user_id = ? ORDER BY id",
                String.class, last, doctor)).containsExactly(
                "Treatment|" + treatment, "Treatment|patient:" + patient, "ExaminationResult|" + result, "ExaminationResult|patient:" + patient,
                "DiagnosisCertificate|" + certificate, "DiagnosisCertificate|patient:" + patient, "Prescription|item:" + item, "Prescription|patient:" + patient,
                "User|" + doctor);
        for (String path : List.of("/fhir/Patient/" + patient, "/fhir/Patient", "/fhir/Practitioner")) {
            problems.addAll(problems(standard, call("DOCTOR", HOME, "GET", path, 200, null)));
        }
        assertThat(problems.stream().distinct()).as("FHIR R4 표준 검증기가 찾은 잘못").isEmpty();
    }

    private static ca.uhn.fhir.validation.FhirValidator standardValidator() {
        ca.uhn.fhir.context.FhirContext context = ca.uhn.fhir.context.FhirContext.forR4Cached();
        var support = new org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain(context.getValidationSupport(),
                new org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport(context),
                new org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService(context));
        return context.newValidator().registerValidatorModule(new org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator(support));
    }

    private static List<String> problems(ca.uhn.fhir.validation.FhirValidator validator, JsonNode resource) {
        return validator.validateWithResult(resource.toString()).getMessages().stream()
                .filter(message -> message.getSeverity().ordinal() >= ca.uhn.fhir.validation.ResultSeverityEnum.ERROR.ordinal())
                .map(message -> resource.path("resourceType").asText() + " " + message.getLocationString().replaceAll("\\[\\d+]", "") + " " + message.getMessage())
                .toList();
    }

    @Test
    @DisplayName("한 진료에 처방이 세 건이면 진료 조회는 취소하지 않은 최근 처방을 주고 목록은 모두 주며 다른 병원에는 없다")
    void treatmentWithSeveralPrescriptions() throws Exception {
        // given
        long patient = patient(null);
        long doctor = idOf("DOCTOR", HOME);
        long treatment = added("INSERT INTO treatments (intt_cd, treatment_date, treatment_status, treatment_type, patient_no, treatment_doc) "
                + "VALUES ('T001', '2026-12-02 09:30:00', 'IN_PROGRESS', 'OUTPATIENT', ?, ?)", patient, doctor);
        String insert = "INSERT INTO prescription (intt_cd, prescription_date, prescription_status, prescription_type, patient_no, prescription_doc, treatment_id) "
                + "VALUES ('T001', ?, ?, 'OUTPATIENT', ?, ?, ?)";
        long first = added(insert, "2026-12-02 09:40:00", "PRESCRIBED", patient, doctor, treatment);
        long second = added(insert, "2026-12-02 09:50:00", "PENDING", patient, doctor, treatment);
        long cancelled = added(insert, "2026-12-02 10:00:00", "CANCELLED", patient, doctor, treatment);
        String path = "/api/prescription/treatment/" + treatment;

        // when
        JsonNode one = call("PHARMACIST", HOME, "GET", path, 200, null);
        JsonNode all = call("PHARMACIST", HOME, "GET", path + "/list", 200, null);
        List<Integer> refused = List.of(status("PHARMACIST", OTHER, "GET", path, null), status("PHARMACIST", OTHER, "GET", path + "/list", null),
                status("STAFF", HOME, "GET", path + "/list", null));

        // then
        assertThat(one.path("prescriptionId").asLong()).isEqualTo(second);
        assertThat(all.findValuesAsText("prescriptionId")).containsExactly(String.valueOf(second), String.valueOf(first), String.valueOf(cancelled));
        assertThat(refused).containsExactly(404, 404, 403);
        assertThat(jdbc.queryForList("SELECT entity_id FROM audit_log WHERE entity_type = 'Prescription' AND action_type = 'READ' AND user_id = ? ORDER BY id DESC LIMIT 2",
                String.class, idOf("PHARMACIST", HOME))).containsExactly("treatment:" + treatment, String.valueOf(second));
    }

    @Test
    @DisplayName("급여일수는 내원일과 투약일을 합쳐 겹친 날을 하루로 세고 취소한 처방은 빼며 조제한 처방은 취소되지 않아 그대로 남는다")
    void benefitDaysLeaveOutCancelledPrescriptions() throws Exception {
        // given
        long patient = patient(null);
        long doctor = idOf("DOCTOR", HOME);
        long treatment = added("INSERT INTO treatments (intt_cd, treatment_date, treatment_status, treatment_type, patient_no, treatment_doc) "
                + "VALUES ('T001', '2019-03-01 09:30:00', 'IN_PROGRESS', 'INPATIENT', ?, ?)", patient, doctor);
        long dispensed = prescriptionOf(patient, doctor, treatment, "2019-03-01 10:00:00", "DISPENSED", 3);
        long wrong = prescriptionOf(patient, doctor, treatment, "2019-03-01 11:00:00", "PRESCRIBED", 10);
        prescriptionOf(patient, doctor, treatment, "2019-02-01 11:00:00", "CANCELLED", 5);

        // when
        int before = benefitDays();
        call("DOCTOR", HOME, "POST", "/api/prescription/" + wrong + "/cancel", 200, Map.of("cancelReason", "용량 정정"));
        int afterCancel = benefitDays();
        prescriptionOf(patient, doctor, treatment, "2019-03-03 11:00:00", "PRESCRIBED", 5);
        int afterAgain = benefitDays();
        int cancelDispensed = status("DOCTOR", HOME, "POST", "/api/prescription/" + dispensed + "/cancel", Map.of("cancelReason", "용량 정정"));
        int afterRefused = benefitDays();

        // then
        assertThat(List.of(before, afterCancel, afterAgain, afterRefused)).containsExactly(10, 3, 7, 7);
        assertThat(cancelDispensed).isNotEqualTo(200);
        assertThat(jdbc.queryForList("SELECT prescription_status FROM prescription WHERE treatment_id = ? ORDER BY prescription_id", String.class, treatment))
                .containsExactly("DISPENSED", "CANCELLED", "CANCELLED", "PRESCRIBED");
        assertThat(jdbc.queryForObject("SELECT SUM(days) FROM prescription_item WHERE prescription_id IN (?, ?)", Integer.class, dispensed, wrong)).isEqualTo(13);
    }

    @Test
    @DisplayName("접수가 의사의 근무 기록을 먼저 잡고 있어도 예약 등록과 변경은 환자를 붙잡은 채 기다리지 않아 둘 다 끝난다")
    void reservationWaitsForDoctorBeforeHoldingPatient() throws Exception {
        // given
        long patient = patient(null);
        long doctor = idOf("DOCTOR", HOME);
        String when = java.time.LocalDate.now().plusDays(40) + " 10:00";
        String moved = java.time.LocalDate.now().plusDays(41) + " 10:00";

        // when
        int created = whileDoctorIsHeld(doctor, patient, () -> status("STAFF", HOME, "POST", "/api/reservation/register",
                Map.of("patientNo", patient, "userId", doctor, "reservationDate", when)));
        long reservation = jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE patient_no = ?", Long.class, patient);
        int changed = whileDoctorIsHeld(doctor, patient, () -> status("STAFF", HOME, "PUT", "/api/reservation/" + reservation,
                Map.of("newReservationDate", moved, "reservationChangeCause", "일정 변경")));

        // then
        assertThat(created).isBetween(200, 201);
        assertThat(changed).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT DATE_FORMAT(reservation_datetime, '%Y-%m-%d %H:%i') FROM reservation WHERE reservation_id = ?",
                String.class, reservation)).isEqualTo(moved);
    }

    private int whileDoctorIsHeld(long doctor, long patient, java.util.concurrent.Callable<Integer> reserve) throws Exception {
        try (var connection = jdbc.getDataSource().getConnection();
             var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + doctor + " FOR UPDATE").close();
                var running = executor.submit(reserve);
                Thread.sleep(2000);
                assertThat(running.isDone()).as("의사의 근무 기록이 풀리기를 기다려야 한다").isFalse();
                statement.executeQuery("SELECT patient_no FROM patient WHERE patient_no = " + patient + " FOR SHARE NOWAIT").close();
                connection.commit();
                return running.get(20, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
            }
        }
    }

    private int benefitDays() throws Exception {
        JsonNode year = call("STAFF", HOME, "GET", "/api/treatment/inpatient-statistics/by-year?year=2019", 200, null);
        JsonNode inpatient = year.findValue("inpatientStatistics");
        assertThat(inpatient.path("visitDays").asInt()).isEqualTo(1);
        return inpatient.path("benefitDays").asInt();
    }

    private long prescriptionOf(long patient, long doctor, long treatment, String when, String status, int days) {
        long prescription = added("INSERT INTO prescription (intt_cd, prescription_date, prescription_status, prescription_type, patient_no, prescription_doc, treatment_id) "
                + "VALUES ('T001', ?, ?, 'INPATIENT', ?, ?, ?)", when, status, patient, doctor, treatment);
        added("INSERT INTO prescription_item (intt_cd, days, dosage, dose, drug_code, drug_name, frequency, total_quantity, unit, prescription_id) "
                + "VALUES ('T001', ?, '식후 30분', '1', '640000100', '타이레놀정', 1, 10, '정', ?)", days, prescription);
        return prescription;
    }

    private long added(String sql, Object... values) {
        org.springframework.jdbc.support.GeneratedKeyHolder key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            java.sql.PreparedStatement statement = connection.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    @ParameterizedTest(name = "{0} 연락처={1} 이메일={2} 주소={3}")
    @CsvSource({"DOCTOR,가림,가림,가림", "NURSE,원문,가림,가림", "STAFF,원문,원문,원문", "MEDICAL_RECORDS,가림,가림,원문", "ADMIN,원문,원문,원문"})
    @DisplayName("FHIR 환자 단건은 일반 상세 화면과 같은 규칙으로 목록은 관리자가 아니면 모두 가리고 다른 병원에는 없는 것으로 보인다")
    void fhirMasksContacts(String role, String tel, String email, String address) throws Exception {
        // given
        String street = "서울시 강남구 테헤란로 123";
        long patient = patient(street);
        String phone = String.format("0100000%04d", 8000 + sequence);
        String mail = "gap" + sequence + "@example.com";
        String number = String.format("001300-%07d", 9_000_800 + sequence);

        // when
        String one = body(role, HOME, "GET", "/fhir/Patient/" + patient + "?reason=" + encoded("전원 의뢰"), 200, null);
        String many = body(role, HOME, "GET", "/fhir/Patient?name=" + encoded("남도현"), 200, null);
        String hidden = body(role, OTHER, "GET", "/fhir/Patient/" + patient, 404, null);
        String otherMany = body(role, OTHER, "GET", "/fhir/Patient?name=" + encoded("남도현"), 200, null);

        // then
        assertThat(List.of(one.contains(phone), one.contains(mail), one.contains(street)))
                .containsExactly(tel.equals("원문"), email.equals("원문"), address.equals("원문"));
        assertThat(List.of(many.contains(phone), many.contains(mail), many.contains(street))).containsOnly(role.equals("ADMIN"));
        assertThat(one + many).doesNotContain(number).doesNotContain(number.replace("-", ""));
        assertThat(hidden).doesNotContain("남도현").doesNotContain(phone);
        assertThat(json.readTree(otherMany).path("total").asInt(-1)).isZero();
        assertThat(jdbc.queryForList("SELECT reason FROM audit_log WHERE action_type = 'READ' AND entity_type = 'Patient' AND entity_id = ? AND user_id = ?",
                String.class, String.valueOf(patient), idOf(role, HOME))).containsExactly("전원 의뢰");
    }

    @Test
    @DisplayName("FHIR 조회 기록과 로그에 환자 이름과 연락처와 주소가 남지 않고 긴 사유와 잘못된 대상은 400 이며 자료를 주지 않는다")
    void fhirRecordHasNoPersonalData(CapturedOutput output) throws Exception {
        // given
        String street = "서울시 강남구 테헤란로 456";
        long patient = patient(street);
        String phone = String.format("0100000%04d", 8000 + sequence);
        long last = jdbc.queryForObject("SELECT MAX(id) FROM audit_log", Long.class);
        int from = output.getAll().length();

        // when
        call("DOCTOR", HOME, "GET", "/fhir/Patient/" + patient, 200, null);
        call("DOCTOR", HOME, "GET", "/fhir/Patient?name=" + encoded("남도현"), 200, null);
        HttpResponse<String> tooLong = exchange("DOCTOR", HOME, "GET", "/fhir/Patient/" + patient + "?reason=" + "a".repeat(201), null);
        int wrong = status("DOCTOR", HOME, "GET", "/fhir/Encounter?subject=Patient/99999999999999999999", null);
        List<String> records = jdbc.queryForList("SELECT CONCAT_WS('|', entity_type, entity_id, before_data, after_data, reason) FROM audit_log WHERE id > ? ORDER BY id",
                String.class, last);

        // then
        assertThat(records).containsExactly("Patient|" + patient, "Patient|search:name");
        assertThat(tooLong.statusCode()).isEqualTo(400);
        assertThat(tooLong.body()).doesNotContain("남도현");
        assertThat(wrong).isEqualTo(400);
        assertThat(output.getAll().substring(from)).doesNotContain("남도현").doesNotContain(phone).doesNotContain(street).doesNotContain("Hibernate:");
    }

    @Test
    @DisplayName("병원을 알 수 없는 옛 휴진은 관리자에게만 미지정으로 보이고 관리자만 지울 수 있다")
    void closureWithoutHospitalIsHandledByAdmin() throws Exception {
        // given
        String date = java.time.LocalDate.now().plusYears(1).withDayOfYear(44).toString();
        String day = "/api/holiday/day/" + date.replace("-", "");
        jdbc.update("INSERT INTO holiday (holiday_date, holiday_national, holiday_reason) VALUES (?, 0, '시설 점검')", date);
        long id = jdbc.queryForObject("SELECT id FROM holiday WHERE holiday_date = ?", Long.class, date);

        // when
        JsonNode staff = call("STAFF", HOME, "GET", day, 200, null).path("data");
        JsonNode admin = call("ADMIN", HOME, "GET", day, 200, null).path("data");
        List<Integer> removed = List.of(status("STAFF", HOME, "DELETE", "/api/holiday/" + id, null),
                status("ADMIN", HOME, "DELETE", "/api/holiday/" + id, null));

        // then
        assertThat(staff.size()).isZero();
        assertThat(admin.findValuesAsText("institutionName")).containsExactly("병원 미지정");
        assertThat(removed).containsExactly(404, 204);
    }

    private static Map<String, Object> holiday(String date, boolean national, String reason) {
        return Map.of("holidayDate", date, "holidayNational", national, "holidayReason", reason);
    }

    private String holidayRow(long id) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', COALESCE(intt_cd, '없음'), holiday_date, holiday_reason) FROM holiday WHERE id = ?", String.class, id);
    }

    private List<String> procedureRows() {
        return jdbc.queryForList("SELECT CONCAT_WS('|', procedure_code, treatment_year, institution_type, patient_count, treatment_count) "
                + "FROM medical_procedure_code_statistics ORDER BY procedure_code", String.class);
    }

    private static byte[] text(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String encoded(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static byte[] sheet(boolean withRow) throws Exception {
        try (var book = new org.apache.poi.hssf.usermodel.HSSFWorkbook(); var out = new java.io.ByteArrayOutputStream()) {
            var rows = book.createSheet();
            List<List<String>> lines = withRow
                    ? List.of(List.of("연도", "종별", "지역코드", "지역", "입내원일수", "급여일수", "진료비", "급여비"),
                            List.of("2024", "병원", "11", "서울", "10", "9", "3000", "2000"))
                    : List.of(List.of("연도", "종별", "지역코드", "지역", "입내원일수", "급여일수", "진료비", "급여비"));
            for (int line = 0; line < lines.size(); line++) {
                var row = rows.createRow(line);
                for (int cell = 0; cell < lines.get(line).size(); cell++) {
                    row.createCell(cell).setCellValue(lines.get(line).get(cell));
                }
            }
            book.write(out);
            return out.toByteArray();
        }
    }

    private void contract(long code, String name, int discount) throws Exception {
        call("ADMIN", HOME, "POST", "/api/contract/create", 201, Map.of("contractCode", code, "contractName", name, "contractRelationship", "기업",
                "contractTelephone", "02-6200-1111", "contractDiscount", discount, "contractManager", "남도현"));
    }

    @Test
    @DisplayName("계약처 목록 문서에는 내 병원 계약처만 들어가고 받은 사람이 기록된다")
    void contractDocumentHoldsOwnInstitutionOnly() throws Exception {
        // given
        contract(8071, "마루상사", 10);
        call("ADMIN", OTHER, "POST", "/api/contract/create", 201, Map.of("contractCode", 8072, "contractName", "바름상사", "contractRelationship", "기업",
                "contractTelephone", "02-6200-1111", "contractDiscount", 10, "contractManager", "남도현"));
        String recorded = "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'Contract' AND entity_id = 'export:pdf:all'";
        int before = jdbc.queryForObject(recorded, Integer.class);

        // when
        byte[] home = client.send(request("STAFF", HOME, "/api/contract/document?format=pdf").GET().build(), HttpResponse.BodyHandlers.ofByteArray()).body();
        byte[] other = client.send(request("STAFF", OTHER, "/api/contract/document?format=pdf").GET().build(), HttpResponse.BodyHandlers.ofByteArray()).body();

        // then
        try (org.apache.pdfbox.pdmodel.PDDocument mine = org.apache.pdfbox.Loader.loadPDF(home);
             org.apache.pdfbox.pdmodel.PDDocument theirs = org.apache.pdfbox.Loader.loadPDF(other)) {
            org.apache.pdfbox.text.PDFTextStripper reader = new org.apache.pdfbox.text.PDFTextStripper();
            assertThat(reader.getText(mine)).contains("마루상사").doesNotContain("바름상사");
            assertThat(reader.getText(theirs)).contains("바름상사").doesNotContain("마루상사");
        }
        assertThat(jdbc.queryForObject(recorded, Integer.class)).isEqualTo(before + 2);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"ADMIN", "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    @DisplayName("직원 상세는 관리자만 원문을 보고 다른 병원에는 없으며 자료를 준 조회만 개인정보 없이 기록된다")
    void staffDetailFollowsRole(String role) throws Exception {
        // given
        long doctor = doctorWithContact();
        long reader = idOf(role, HOME);
        long last = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM audit_log", Long.class);

        // when
        String raw = body(role, HOME, "GET", "/api/users/" + doctor, 200, null);
        String hidden = body(role, OTHER, "GET", "/api/users/" + doctor, 404, null);

        // then
        JsonNode shown = json.readTree(raw);
        boolean admin = role.equals("ADMIN");
        assertThat(shown.path("name").asText()).isEqualTo("정해인");
        assertThat(shown.path("telNum").asText()).isEqualTo(admin ? "01062007788" : "*******7788");
        assertThat(shown.path("email").asText()).isEqualTo(admin ? "clinic.room@example.com" : "cl***@example.com");
        assertThat(List.of(shown.path("address").isNull(), shown.path("birth").isNull(), shown.path("loginId").isNull())).containsOnly(!admin);
        assertThat(List.of(raw.contains("01062007788"), raw.contains("clinic.room"), raw.contains("세종대로 77"), raw.contains("1979-03-04"),
                raw.contains("DOCTOR-" + HOME))).containsOnly(admin);
        assertThat(hidden).doesNotContain("정해인").doesNotContain("01062007788");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', user_id, action_type, entity_type, entity_id, before_data, after_data, reason) "
                + "FROM audit_log WHERE id > ? AND entity_type = 'User' ORDER BY id", String.class, last))
                .containsExactly(reader + "|READ|User|" + doctor);
    }

    @ParameterizedTest(name = "{0}{1}")
    @CsvSource({"/api/treatment,''", "/api/treatment,&patientNo=", "/api/treatment,&doctorId=", "/api/treatment,&treatmentType=OUTPATIENT",
            "/api/treatment,&treatmentStatus=COMPLETED", "/api/reservation,''", "/api/reservation,&patientNo=", "/api/reservation,&status=CONFIRMED"})
    @DisplayName("진료와 예약 목록은 보여 주는 줄이 늘어도 조회문 수가 늘지 않고 이름과 전체 건수와 병원 구분과 감사 기록이 그대로다")
    void listQueriesDoNotGrowWithRows(String path, String condition) throws Exception {
        // given
        int rows = 12;
        String day = "2099-01-01 00:00:";
        List<Long> patients = new java.util.ArrayList<>();
        List<Long> doctors = new java.util.ArrayList<>();
        List<Long> departments = new java.util.ArrayList<>();
        org.hibernate.stat.Statistics statistics = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean before = statistics.isStatisticsEnabled();
        try {
            for (int row = 0; row < rows; row++) {
                departments.add(added("INSERT INTO department (department_code, department_name, department_type) VALUES (?, ?, 'CLINICAL')",
                        "LIST" + row, "협진과" + row));
                doctors.add(added("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                        + "VALUES (?, ?, 'unusable', 'DOCTOR', 'ACTIVE', ?, ?)", "list-doctor-" + row, "윤서" + row, HOME, departments.get(row)));
                jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                        + "SELECT ?, institution_id, TRUE FROM institution WHERE institution_code = ?", doctors.get(row), HOME);
                patients.add(patient(null));
                jdbc.update("UPDATE patient SET patient_name = ? WHERE patient_no = ?", "한결" + row, patients.get(row));
            }
            for (int row = 0; row < rows * 3; row++) {
                long patient = patients.get(row < rows ? 0 : row % rows);
                int doctor = row >= rows && row < rows * 2 ? 0 : row % rows;
                String when = day + String.format("%02d", row);
                jdbc.update("INSERT INTO treatments (patient_no, treatment_doc, department_id, treatment_type, treatment_status, treatment_date, intt_cd) "
                        + "VALUES (?, ?, ?, 'OUTPATIENT', 'COMPLETED', ?, ?)", patient, doctors.get(doctor), departments.get(doctor), when, HOME);
                jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) "
                        + "VALUES (?, ?, ?, 'CONFIRMED', ?)", patient, doctors.get(doctor), when, HOME);
            }
            jdbc.update("INSERT INTO treatments (treatment_doc, treatment_type, treatment_status, treatment_date, intt_cd) "
                    + "VALUES (?, 'OUTPATIENT', 'COMPLETED', '2099-01-01 00:00:34.5', ?)", doctors.get(0), HOME);
            jdbc.update("INSERT INTO reservation (patient_no, reservation_datetime, reservation_status, intt_cd) "
                    + "VALUES (?, '2099-01-01 00:00:34.5', 'CONFIRMED', ?)", patients.get(0), HOME);
            boolean visits = path.endsWith("treatment");
            String filter = condition.replaceAll("patientNo=$", "patientNo=" + patients.get(0)).replaceAll("doctorId=$", "doctorId=" + doctors.get(0));
            String list = path + "?page=0&sort=" + (visits ? "treatmentDate" : "reservationDate") + ",desc" + filter + "&size=";
            statistics.setStatisticsEnabled(true);
            body("DOCTOR", HOME, "GET", list + "1", 200, null);
            long audits = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class);

            // when
            long few = statementsFor(statistics, list + "2");
            long many = statementsFor(statistics, list + rows);
            JsonNode page = call("DOCTOR", HOME, "GET", list + rows, 200, null);
            JsonNode foreign = call("DOCTOR", OTHER, "GET", path + "?page=0&size=100", 200, null);

            // then
            assertThat(many).as("두 줄일 때와 " + rows + "줄일 때의 조회문 수").isEqualTo(few);
            assertThat(page.path("content")).hasSize(rows);
            String table = visits ? "treatments" : "reservation";
            String doctorColumn = visits ? "treatment_doc" : "user_id";
            String dateColumn = visits ? "treatment_date" : "reservation_datetime";
            String where = condition.startsWith("&patientNo") ? " AND r.patient_no = " + patients.get(0)
                    : condition.startsWith("&doctorId") ? " AND r.treatment_doc = " + doctors.get(0)
                    : condition.startsWith("&treatmentType") ? " AND r.treatment_type = 'OUTPATIENT'"
                    : condition.startsWith("&treatmentStatus") ? " AND r.treatment_status = 'COMPLETED'"
                    : condition.startsWith("&status") ? " AND r.reservation_status = 'CONFIRMED'" : "";
            assertThat(page.path("totalElements").asLong()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM " + table
                    + " r WHERE r.intt_cd = ?" + where, Long.class, HOME));
            List<String> shown = new java.util.ArrayList<>();
            for (JsonNode item : page.path("content")) {
                shown.add(java.util.stream.Stream.of(visits ? "treatmentId" : "reservationId", "patientNo", "patientName", visits ? "doctorId" : "userId",
                                visits ? "doctorName" : "userName", "departmentName")
                        .map(name -> item.path(name).isNull() || item.path(name).isMissingNode() ? "-" : item.path(name).asText())
                        .collect(java.util.stream.Collectors.joining("|")));
            }
            assertThat(shown).as("이어진 정보가 비어 있는 줄도 빠지지 않는다").filteredOn(line -> line.contains("|-|-")).hasSizeGreaterThanOrEqualTo(
                    visits && condition.startsWith("&patientNo") ? 0 : 1);
            assertThat(shown).isEqualTo(jdbc.queryForList("SELECT CONCAT_WS('|', r." + (visits ? "treatment_id" : "reservation_id")
                    + ", COALESCE(p.patient_no, '-'), COALESCE(p.patient_name, '-'), COALESCE(u.id, '-'), COALESCE(u.name, '-'), "
                    + (visits ? "COALESCE(d.department_name, '-')" : "'-'") + ") FROM " + table + " r "
                    + "LEFT JOIN patient p ON p.patient_no = r.patient_no LEFT JOIN `user` u ON u.id = r." + doctorColumn
                    + (visits ? " LEFT JOIN department d ON d.id = r.department_id" : "")
                    + " WHERE r.intt_cd = ?" + where + " ORDER BY r." + dateColumn + " DESC LIMIT " + rows, String.class, HOME));
            assertThat(foreign.toString()).doesNotContain("한결").doesNotContain("윤서");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class)).as("조회할 때마다 감사 기록 한 줄").isEqualTo(audits + 8);
        } finally {
            statistics.setStatisticsEnabled(before);
            jdbc.update("DELETE FROM treatments WHERE treatment_date >= '2099-01-01'");
            jdbc.update("DELETE FROM reservation WHERE reservation_datetime >= '2099-01-01'");
            patients.forEach(patient -> jdbc.update("DELETE FROM patient WHERE patient_no = ?", patient));
            jdbc.update("DELETE FROM user_institution WHERE user_id IN (SELECT id FROM `user` WHERE login_id LIKE 'list-doctor-%')");
            jdbc.update("DELETE FROM `user` WHERE login_id LIKE 'list-doctor-%'");
            jdbc.update("DELETE FROM department WHERE department_code LIKE 'LIST%'");
        }
    }

    private record Visits(List<Long> patients, List<Long> doctors) {
    }

    private Visits visitPeople() throws Exception {
        List<Long> patients = new java.util.ArrayList<>();
        List<Long> doctors = new java.util.ArrayList<>();
        for (int row = 0; row < 12; row++) {
            long department = added("INSERT INTO department (department_code, department_name, department_type) VALUES (?, ?, 'CLINICAL')",
                    "LIST" + row, "협진과" + row);
            doctors.add(added("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                    + "VALUES (?, ?, 'unusable', 'DOCTOR', 'ACTIVE', ?, ?)", "list-doctor-" + row, "윤서" + row, HOME, department));
            patients.add(patient(null));
            jdbc.update("UPDATE patient SET patient_name = ? WHERE patient_no = ?", "한결" + row, patients.get(row));
        }
        return new Visits(patients, doctors);
    }

    private void visits(Visits people, String institution, String at, int rows) {
        List<Object[]> people12 = new java.util.ArrayList<>();
        for (int row = 0; row < rows; row++) {
            people12.add(new Object[] {people.patients().get(row % 12), people.doctors().get((row + 5) % 12), at, institution});
        }
        jdbc.batchUpdate("INSERT INTO check_in (patient_no, user_id, check_in_date, check_in_status, intt_cd) VALUES (?, ?, ?, 'COMPLETED', ?)", people12);
        jdbc.batchUpdate("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) "
                + "VALUES (?, ?, ?, 'CONFIRMED', ?)", people12);
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, department_id, treatment_type, treatment_status, treatment_date, intt_cd) "
                + "SELECT c.check_in_id, c.patient_no, c.user_id, u.department_id, 'OUTPATIENT', 'COMPLETED', c.check_in_date, c.intt_cd FROM check_in c "
                + "JOIN `user` u ON u.id = c.user_id WHERE c.check_in_date = ? AND c.intt_cd = ? ORDER BY c.check_in_id", at, institution);
        jdbc.update("INSERT INTO prescription (treatment_id, patient_no, prescription_doc, prescription_date, prescription_status, prescription_type, prescription_memo, intt_cd) "
                + "SELECT treatment_id, patient_no, treatment_doc, treatment_date, 'PENDING', 'OUTPATIENT', IF(treatment_id % 2 = 0, '식후', NULL), intt_cd FROM treatments "
                + "WHERE treatment_date = ? AND intt_cd = ? ORDER BY treatment_id", at, institution);
        for (String drug : List.of("나약", "가약")) {
            jdbc.update("INSERT INTO prescription_item (intt_cd, days, dosage, dose, drug_code, drug_name, frequency, total_quantity, unit, prescription_id) "
                    + "SELECT intt_cd, 3, '식후 30분', '1', '640000100', CONCAT(?, prescription_id), 1, 3, '정', prescription_id FROM prescription "
                    + "WHERE prescription_date = ? AND intt_cd = ? AND prescription_id % 5 <> 0 ORDER BY prescription_id", drug, at, institution);
        }
        jdbc.update("INSERT INTO payment (treatment_id, patient_no, payment_status, payment_total_amount, payment_self_pay, payment_insurance_money, "
                + "payment_current_money, payment_remain_money, payment_method, payment_date, intt_cd) "
                + "SELECT treatment_id, patient_no, IF(treatment_id % 3 = 0, 'UNPAID', 'PAID'), 50000, IF(treatment_id % 3 = 0, NULL, 15000), IF(treatment_id % 3 = 0, NULL, 35000), "
                + "IF(treatment_id % 3 = 0, NULL, 15000), IF(treatment_id % 3 = 0, NULL, 0), IF(treatment_id % 3 = 0, NULL, 'CARD'), treatment_date, intt_cd "
                + "FROM treatments WHERE treatment_date = ? AND intt_cd = ? ORDER BY treatment_id", at, institution);
    }

    private void removeVisits() {
        jdbc.update("DELETE FROM payment WHERE payment_date >= '2099-01-01'");
        jdbc.update("DELETE FROM prescription_item WHERE prescription_id IN (SELECT prescription_id FROM prescription WHERE prescription_date >= '2099-01-01')");
        jdbc.update("DELETE FROM prescription WHERE prescription_date >= '2099-01-01'");
        jdbc.update("DELETE FROM treatments WHERE treatment_date >= '2099-01-01'");
        jdbc.update("DELETE FROM check_in WHERE check_in_date >= '2099-01-01'");
        jdbc.update("DELETE FROM reservation WHERE reservation_datetime >= '2099-01-01'");
        jdbc.update("DELETE FROM patient WHERE patient_name LIKE '한결%'");
        jdbc.update("DELETE FROM `user` WHERE login_id LIKE 'list-doctor-%'");
        jdbc.update("DELETE FROM department WHERE department_code LIKE 'LIST%'");
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"DOCTOR,/api/treatment/date-range", "DOCTOR,/api/reservation/date-range", "DOCTOR,/api/prescription/date-range", "STAFF,/api/payment/date-range",
            "DOCTOR,/api/prescription", "DOCTOR,/api/prescription/status/PENDING", "DOCTOR,/api/prescription/type/OUTPATIENT",
            "STAFF,/api/payment", "STAFF,/api/payment/status/PAID"})
    @DisplayName("기간별 목록과 처방과 수납 목록은 줄이 늘어도 조회문 수가 늘지 않고 사람과 약품이 줄마다 맞게 붙는다")
    void relatedRowsAreReadAtOnce(String role, String path) throws Exception {
        // given
        org.hibernate.stat.Statistics statistics = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean before = statistics.isStatisticsEnabled();
        try {
            Visits people = visitPeople();
            visits(people, HOME, "2099-01-01 09:00:00", 3);
            visits(people, HOME, "2099-02-01 09:00:00", 36);
            boolean period = path.endsWith("date-range");
            String dateName = path.contains("treatment") ? "treatmentDate" : path.contains("reservation") ? "reservationDate"
                    : path.contains("prescription") ? "prescriptionDate" : "paymentDate";
            String few = path + (period ? "?start=2099-01-01&end=2099-01-01" : "?size=3&sort=" + dateName + ",desc");
            String many = path + (period ? "?start=2099-02-01&end=2099-02-01" : "?size=24&sort=" + dateName + ",desc");
            statistics.setStatisticsEnabled(true);
            body(role, HOME, "GET", few, 200, null);

            // when
            long fewStatements = statementsFor(statistics, role, few);
            long manyStatements = statementsFor(statistics, role, many);
            JsonNode shown = call(role, HOME, "GET", many, 200, null);
            String list = period ? path.contains("payment") ? "/data" : "" : "/content";
            JsonNode rows = shown.at(list);
            JsonNode foreign = call(role, OTHER, "GET", many, 200, null);

            // then
            assertThat(manyStatements).as("3줄과 " + rows.size() + "줄의 조회문 수").isEqualTo(fewStatements);
            assertThat(rows.size()).isEqualTo(period ? 36 : 24);
            assertThat(foreign.at(list).isArray()).isTrue();
            assertThat(foreign.at(list)).isEmpty();
            for (JsonNode row : rows) {
                assertThat(people.patients()).contains(row.path("patientNo").asLong());
                if (!path.contains("payment")) {
                    assertThat(row.path("patientName").asText()).isEqualTo("한결" + people.patients().indexOf(row.path("patientNo").asLong()));
                }
                if (path.contains("prescription")) {
                    long id = row.path("prescriptionId").asLong();
                    List<String> drugs = new java.util.ArrayList<>();
                    row.path("prescriptionItems").forEach(item -> drugs.add(item.path("drugName").asText()));
                    assertThat(drugs).isEqualTo(id % 5 == 0 ? List.of() : List.of("나약" + id, "가약" + id));
                    assertThat(row.path("prescriptionDocName").asText()).isEqualTo("윤서" + people.doctors().indexOf(row.path("prescriptionDocId").asLong()));
                }
            }
        } finally {
            statistics.setStatisticsEnabled(before);
            removeVisits();
        }
    }

    @ParameterizedTest(name = "{0} {1} {2} 기본 정렬={3}")
    @CsvSource({"DOCTOR,/api/treatment,treatmentId,treatmentDate", "DOCTOR,/api/reservation,reservationId,reservationDate",
            "DOCTOR,/api/prescription,prescriptionId,prescriptionDate", "STAFF,/api/payment,paymentId,paymentDate", "STAFF,/api/patient,patientNo,patientGender"})
    @DisplayName("정렬 값이 모두 같아도 쪽을 넘기면 번호순으로 이어져 겹치거나 빠지는 줄이 없고 없는 항목으로 정렬하면 400 이다")
    void pagesNeitherRepeatNorSkip(String role, String path, String id, String sort) throws Exception {
        // given
        try {
            visits(visitPeople(), HOME, "2099-01-01 09:00:00", 60);

            for (String direction : List.of("asc", "desc")) {
                // when
                List<Long> read = new java.util.ArrayList<>();
                JsonNode page;
                int number = 0;
                do {
                    page = call(role, HOME, "GET", path + "?size=7&page=" + number++ + "&sort=" + sort + "," + direction, 200, null);
                    page.path("content").forEach(row -> {
                        if (!path.endsWith("patient") || row.path("patientName").asText().startsWith("한결")) {
                            read.add(row.path(id).asLong());
                        }
                    });
                } while (!page.path("content").isEmpty());

                // then
                assertThat(read).doesNotHaveDuplicates().hasSize(path.endsWith("patient") ? 12 : number(path));
                List<Long> same = read.stream().filter(value -> path.endsWith("patient") || newest(path).contains(value)).toList();
                assertThat(same).isSortedAccordingTo(direction.equals("asc") ? java.util.Comparator.naturalOrder() : java.util.Comparator.reverseOrder());
            }
            assertThat(status(role, HOME, "GET", path + "?sort=id,desc", null)).isEqualTo(200);
            assertThat(body(role, HOME, "GET", path + "?sort=nothing", 400, null)).contains("정렬 기준이 올바르지 않습니다.").doesNotContain("nothing");
        } finally {
            removeVisits();
        }
    }

    private static String tableOf(String path) {
        return path.endsWith("treatment") ? "treatments" : path.substring(path.lastIndexOf('/') + 1);
    }

    private static String dateOf(String path) {
        return path.endsWith("reservation") ? "reservation_datetime" : path.substring(path.lastIndexOf('/') + 1) + "_date";
    }

    private int number(String path) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tableOf(path) + " WHERE intt_cd = ?", Integer.class, HOME);
    }

    private List<Long> newest(String path) {
        return jdbc.queryForList("SELECT " + path.substring(path.lastIndexOf('/') + 1) + "_id FROM " + tableOf(path)
                + " WHERE intt_cd = ? AND " + dateOf(path) + " >= '2099-01-01'", Long.class, HOME);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"ADMIN,/api/users", "STAFF,/api/contract/list", "STAFF,/api/contract/relay", "STAFF,/api/medicalfee", "STAFF,/api/medicaltype",
            "DOCTOR,/api/diagnosis/kcd/search?keyword=A", "DOCTOR,/api/payment/date-range", "STAFF,/api/payment/date-range?start=2026-12-01"})
    @DisplayName("다른 목록도 없는 항목으로 정렬하거나 필수 값을 빼면 500 이 아니라 400 이다")
    void badRequestsAreNotServerErrors(String role, String path) throws Exception {
        // given
        String bad = path.contains("date-range") ? path : path + (path.contains("?") ? "&" : "?") + "sort=nothing";

        // when
        int answer = status(role.equals("DOCTOR") && path.contains("payment") ? "ADMIN" : role, HOME, "GET", bad, null);
        int normal = path.contains("date-range") ? 200 : status(role, HOME, "GET", path, null);

        // then
        assertThat(List.of(answer, normal)).containsExactly(400, 200);
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"DOCTOR,/api/treatment", "DOCTOR,/api/reservation", "DOCTOR,/api/prescription", "STAFF,/api/payment"})
    @DisplayName("엑셀 내보내기는 500줄 묶음을 넘어도 조건에 맞는 줄을 빠짐없이 같은 순서와 같은 표기로 담고 조회문은 묶음 수만큼만 늘며 기록은 한 줄이고 기록하지 못하면 파일을 주지 않는다")
    void exportsEveryRowInChunks(String role, String path) throws Exception {
        // given
        org.hibernate.stat.Statistics statistics = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean before = statistics.isStatisticsEnabled();
        try {
            Visits people = visitPeople();
            visits(people, HOME, "2099-03-01 09:00:00", 20);
            visits(people, HOME, "2099-02-01 09:00:00.123456", 500);
            visits(people, HOME, "2099-02-01 09:00:00.123457", 510);
            visits(people, OTHER, "2099-02-01 09:00:00", 5);
            String id = path.substring(path.lastIndexOf('/') + 1) + "_id";
            String select = "SELECT CONCAT_WS('|', " + switch (path) {
                case "/api/treatment" -> "r.treatment_id, r.patient_no, p.patient_name, u.name, DATE_FORMAT(r.treatment_date, IF(MICROSECOND(r.treatment_date) = 0, '%Y-%m-%dT%H:%i', '%Y-%m-%dT%H:%i:%s.%f')), r.treatment_status, "
                        + "r.treatment_type, d.department_name) FROM treatments r JOIN `user` u ON u.id = r.treatment_doc JOIN department d ON d.id = r.department_id";
                case "/api/reservation" -> "r.reservation_id, CONCAT('N', LPAD(r.patient_no, 7, '0')), p.patient_name, DATE_FORMAT(r.reservation_datetime, IF(MICROSECOND(r.reservation_datetime) = 0, '%Y-%m-%dT%H:%i', '%Y-%m-%dT%H:%i:%s.%f')), "
                        + "r.reservation_status, u.name) FROM reservation r JOIN `user` u ON u.id = r.user_id";
                case "/api/prescription" -> "r.prescription_id, r.patient_no, p.patient_name, u.name, DATE_FORMAT(r.prescription_date, IF(MICROSECOND(r.prescription_date) = 0, '%Y-%m-%dT%H:%i', '%Y-%m-%dT%H:%i:%s.%f')), r.prescription_status, "
                        + "r.prescription_type, COALESCE(r.prescription_memo, '')) FROM prescription r JOIN `user` u ON u.id = r.prescription_doc";
                default -> "r.payment_id, CONCAT('N', LPAD(r.patient_no, 7, '0')), p.patient_name, r.treatment_id, r.payment_status, '50,000원', IF(r.payment_self_pay IS NULL, '', '15,000원'), "
                        + "IF(r.payment_insurance_money IS NULL, '', '35,000원'), IF(r.payment_current_money IS NULL, '0', '15,000원'), IF(r.payment_remain_money IS NULL, '', '0원'), "
                        + "COALESCE(r.payment_method, ''), DATE_FORMAT(r.payment_date, IF(MICROSECOND(r.payment_date) = 0, '%Y-%m-%dT%H:%i', '%Y-%m-%dT%H:%i:%s.%f'))) FROM payment r";
            } + " JOIN patient p ON p.patient_no = r.patient_no WHERE r.intt_cd = 'T001' AND p.patient_name LIKE '한결%'";
            String all = " AND r." + dateOf(path) + " >= '2099-01-01' ORDER BY r." + id;
            String byDate = path.endsWith("treatment") ? "r." + id : "r." + dateOf(path) + ", r." + id;
            Map<String, String> cases = new java.util.LinkedHashMap<>();
            cases.put("?startDate=2099-02-01&endDate=2099-03-01", " AND r." + dateOf(path) + " >= '2099-01-01' ORDER BY " + byDate);
            cases.put("?startDate=2099-03-02&endDate=2099-03-03", " AND 1 = 0");
            if (path.endsWith("payment")) {
                cases.put("?status=PAID", " AND r.payment_status = 'PAID'" + all);
                cases.put("?startDate=2099-02-01&endDate=2099-02-01&status=UNPAID", " AND r.payment_status = 'UNPAID' AND r.payment_date < '2099-02-02'" + all);
            } else {
                cases.put("?patientNo=" + people.patients().get(4), " AND r.patient_no = " + people.patients().get(4) + all);
            }
            if (path.endsWith("treatment") || path.endsWith("prescription")) {
                cases.put("?doctorId=" + people.doctors().get(3), " AND u.id = " + people.doctors().get(3) + all);
            }
            jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) SELECT ?, institution_id, TRUE FROM institution WHERE institution_code = ?",
                    people.doctors().get(3), HOME);
            statistics.setStatisticsEnabled(true);

            for (Map.Entry<String, String> one : cases.entrySet()) {
                long audits = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class);
                statistics.clear();

                // when
                List<String> written = exported(role, path + "/export" + one.getKey());

                // then
                assertThat(written).as(one.getKey()).isEqualTo(jdbc.queryForList(select + one.getValue(), String.class));
                assertThat(statistics.getPrepareStatementCount()).as("조회문 수 " + one.getKey()).isLessThanOrEqualTo(15);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class)).isEqualTo(audits + 1);
            }
            if (!path.endsWith("payment")) {
                assertThat(status(role, OTHER, "GET", path + "/export?patientNo=" + people.patients().get(4), null)).as("다른 병원 환자").isEqualTo(404);
            }
            List<String> everything = exported(role, path + "/export");
            assertThat(everything).hasSize(number(path)).containsAll(jdbc.queryForList(select + all, String.class));
            jdbc.execute("RENAME TABLE audit_log TO audit_log_away");
            try {
                HttpResponse<String> refused = exchange(role, HOME, "GET", path + "/export", null);
                assertThat(refused.statusCode()).as("기록하지 못한 내보내기").isEqualTo(500);
                assertThat(refused.headers().firstValue("Content-Disposition")).isEmpty();
                assertThat(json.readTree(refused.body()).path("errorCode").asText()).isEqualTo("INTERNAL_SERVER_ERROR");
            } finally {
                jdbc.execute("RENAME TABLE audit_log_away TO audit_log");
            }
        } finally {
            statistics.setStatisticsEnabled(before);
            jdbc.update("DELETE FROM user_institution WHERE user_id IN (SELECT id FROM `user` WHERE login_id LIKE 'list-doctor-%')");
            removeVisits();
        }
    }

    @Test
    @DisplayName("영수증 PDF 는 받은 금액이 확정된 수납만 한 쪽으로 주고 앞으로 올 가장 가까운 예약을 적으며 권한 없는 역할과 다른 병원은 막고 준 것만 기록한다")
    void receiptIsGivenAsPdf() throws Exception {
        // given
        try {
            Visits people = visitPeople();
            visits(people, HOME, "2099-02-01 09:00:00", 8);
            List<Long> paid = jdbc.queryForList("SELECT payment_id FROM payment WHERE intt_cd = 'T001' AND payment_status = 'PAID' "
                    + "AND payment_date >= '2099-01-01' ORDER BY payment_id", Long.class);
            long payment = paid.get(0);
            long unpaid = jdbc.queryForObject("SELECT MIN(payment_id) FROM payment WHERE intt_cd = 'T001' AND payment_status = 'UNPAID' "
                    + "AND payment_date >= '2099-01-01'", Long.class);
            long patient = jdbc.queryForObject("SELECT patient_no FROM payment WHERE payment_id = ?", Long.class, payment);
            jdbc.update("UPDATE reservation SET reservation_status = 'CANCELLED' WHERE patient_no = ?", patient);
            jdbc.update("UPDATE reservation SET reservation_status = 'CONFIRMED', reservation_datetime = '2099-01-05 14:30:00' "
                    + "WHERE patient_no = ? AND intt_cd = 'T001' ORDER BY reservation_id LIMIT 1", patient);
            for (String[] other : new String[][] {{"2099-01-04 09:00:00", "COMPLETED", HOME}, {"2099-01-03 09:00:00", "CONFIRMED", OTHER},
                    {"2020-01-02 09:00:00", "CONFIRMED", HOME}, {"2099-01-06 09:00:00", "PENDING", HOME}}) {
                jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) VALUES (?, ?, ?, ?, ?)",
                        patient, people.doctors().get(0), other[0], other[1], other[2]);
            }
            String path = "/api/payment/" + payment + "/receipt";
            String printed = "SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_PRINT' AND entity_type = 'Payment' AND entity_id = '" + payment + "'";

            // when
            HttpResponse<byte[]> given = client.send(request("STAFF", HOME, path).GET().build(), HttpResponse.BodyHandlers.ofByteArray());

            // then
            assertThat(given.statusCode()).isEqualTo(200);
            assertThat(given.headers().firstValue("Content-Type").orElse("")).startsWith("application/pdf");
            assertThat(given.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
            try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(given.body())) {
                assertThat(pdf.getNumberOfPages()).isEqualTo(1);
                assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf)).contains("한빛병원T001", "한결", "50,000", "2099-01-05 14:30");
            }
            assertThat(jdbc.queryForObject(printed, Integer.class)).isEqualTo(1);
            assertThat(status("ADMIN", HOME, "GET", path, null)).isEqualTo(200);
            for (String role : List.of("DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS")) {
                assertThat(status(role, HOME, "GET", path, null)).as(role).isEqualTo(403);
            }
            assertThat(status("STAFF", OTHER, "GET", path, null)).isEqualTo(404);
            assertThat(status("STAFF", HOME, "GET", "/api/payment/" + unpaid + "/receipt", null)).isEqualTo(400);
            assertThat(jdbc.queryForObject(printed, Integer.class)).isEqualTo(2);
            jdbc.update("UPDATE reservation SET reservation_datetime = '2099-01-02 08:10:00' WHERE patient_no = ? AND reservation_status = 'PENDING'", patient);
            byte[] later = client.send(request("STAFF", HOME, path).GET().build(), HttpResponse.BodyHandlers.ofByteArray()).body();
            try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(later)) {
                assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf)).contains("2099-01-02 08:10");
            }
            jdbc.update("UPDATE treatments SET treatment_status = 'CANCELLED' WHERE treatment_id = (SELECT treatment_id FROM payment WHERE payment_id = ?)", payment);
            long received = jdbc.queryForObject("SELECT payment_current_money FROM payment WHERE payment_id = ?", Long.class, payment);
            String printedAs = "SELECT after_data FROM audit_log WHERE action_type = 'DOCUMENT_PRINT' AND entity_id = '" + payment + "' ORDER BY id DESC LIMIT 1";
            for (long refund : new long[] {1_000L, received}) {
                jdbc.update("UPDATE payment SET payment_status = 'REFUNDED', refund_amount = ?, payment_current_money = ?, refund_date = '2099-01-07 10:00:00' "
                        + "WHERE payment_id = ?", refund, received - refund, payment);
                HttpResponse<byte[]> refunded = client.send(request("STAFF", HOME, path).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                boolean all = refund == received;
                assertThat(refunded.statusCode()).isEqualTo(200);
                assertThat(java.net.URLDecoder.decode(refunded.headers().firstValue("Content-Disposition").orElse(""), java.nio.charset.StandardCharsets.UTF_8))
                        .contains((all ? "진료비환불내역_" : "진료비영수증_") + payment);
                try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(refunded.body())) {
                    String written = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
                    assertThat(pdf.getNumberOfPages()).isEqualTo(1);
                    assertThat(written).contains("취소된 진료", "최초 수납액 " + String.format("%,d", received), "환불액 " + String.format("%,d", refund),
                            "최종 수납액 " + String.format("%,d", received - refund), "2099-01-07");
                    assertThat(written.contains("영수증이 아닙니다")).isEqualTo(all);
                }
                assertThat(jdbc.queryForObject(printedAs, String.class)).contains(all ? "refund statement" : "receipt");
            }
        } finally {
            jdbc.update("DELETE FROM reservation WHERE reservation_datetime = '2020-01-02 09:00:00'");
            removeVisits();
        }
    }

    private List<String> exported(String role, String path) throws Exception {
        HttpResponse<byte[]> response = client.send(request(role, HOME, path).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        List<String> lines = new java.util.ArrayList<>();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response.body()))) {
            var sheet = workbook.getSheetAt(0);
            int columns = sheet.getRow(0).getLastCellNum();
            for (int line = 1; line <= sheet.getLastRowNum(); line++) {
                List<String> cells = new java.util.ArrayList<>();
                for (int column = 0; column < columns; column++) {
                    var cell = sheet.getRow(line).getCell(column);
                    cells.add(cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC
                            ? String.valueOf((long) cell.getNumericCellValue()) : cell.getStringCellValue());
                }
                lines.add(String.join("|", cells));
            }
        }
        return lines;
    }

    private long statementsFor(org.hibernate.stat.Statistics statistics, String path) throws Exception {
        return statementsFor(statistics, "DOCTOR", path);
    }

    private long statementsFor(org.hibernate.stat.Statistics statistics, String role, String path) throws Exception {
        long least = Long.MAX_VALUE;
        for (int attempt = 0; attempt < 3; attempt++) {
            statistics.clear();
            body(role, HOME, "GET", path, 200, null);
            least = Math.min(least, statistics.getPrepareStatementCount());
        }
        return least;
    }

    @ParameterizedTest(name = "{0} 진료={1} 예약={1} 처방={2}")
    @CsvSource({"ADMIN,200,200", "DOCTOR,200,200", "NURSE,200,200", "STAFF,200,403", "PHARMACIST,403,200", "MEDICAL_RECORDS,403,403"})
    @DisplayName("진료와 예약과 처방 상세의 의사 연락처는 관리자만 원문이고 볼 수 있는 역할과 병원은 그대로다")
    void doctorContactIsMaskedInClinicalDetails(String role, int visit, int prescription) throws Exception {
        // given
        long doctor = doctorWithContact();
        long patient = patient(null);
        jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) VALUES (?, ?, NOW(6), 'CONFIRMED', ?)",
                patient, doctor, HOME);
        jdbc.update("INSERT INTO treatments (patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, intt_cd) "
                + "VALUES (?, ?, 'OUTPATIENT', 'COMPLETED', NOW(6), ?)", patient, doctor, HOME);
        long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
        jdbc.update("INSERT INTO prescription (treatment_id, patient_no, prescription_doc, prescription_date, prescription_status, prescription_type, intt_cd) "
                + "VALUES (?, ?, ?, NOW(6), 'PENDING', 'OUTPATIENT', ?)", treatment, patient, doctor, HOME);
        Map<String, Integer> paths = new java.util.LinkedHashMap<>();
        paths.put("/api/treatment/" + treatment, visit);
        paths.put("/api/reservation/" + jdbc.queryForObject("SELECT MAX(reservation_id) FROM reservation", Long.class), visit);
        paths.put("/api/prescription/" + jdbc.queryForObject("SELECT MAX(prescription_id) FROM prescription", Long.class), prescription);

        for (Map.Entry<String, Integer> path : paths.entrySet()) {
            // when
            String shown = body(role, HOME, "GET", path.getKey(), path.getValue(), null);
            int foreign = status(role, OTHER, "GET", path.getKey(), null);

            // then
            boolean allowed = path.getValue() == 200;
            boolean admin = role.equals("ADMIN");
            assertThat(foreign).as(path.getKey()).isEqualTo(allowed ? 404 : 403);
            assertThat(List.of(shown.contains("01062007788"), shown.contains("clinic.room@example.com"))).as(path.getKey()).containsOnly(admin);
            assertThat(List.of(shown.contains("\"*******7788\""), shown.contains("\"cl***@example.com\""))).as(path.getKey()).containsOnly(allowed && !admin);
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"ADMIN", "DOCTOR", "NURSE", "STAFF"})
    @DisplayName("직군별과 부서별 직원 목록은 이름과 부서를 주고 주소와 생년월일과 아이디는 관리자에게만 준다")
    void colleagueListsHidePersonalData(String role) throws Exception {
        // given
        long doctor = doctorWithContact();
        long department = jdbc.queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, doctor);

        for (String path : List.of("/api/users/role/DOCTOR", "/api/users/department/" + department)) {
            // when
            String shown = body(role, HOME, "GET", path, 200, null);

            // then
            boolean admin = role.equals("ADMIN");
            assertThat(json.readTree(shown).findValuesAsText("id")).contains(String.valueOf(doctor));
            assertThat(shown).contains("정해인").contains("\"departmentName\":\"내과\"").contains("ACTIVE");
            assertThat(List.of(shown.contains("01062007788"), shown.contains("clinic.room"), shown.contains("세종대로 77"), shown.contains("1979-03-04"),
                    shown.contains("DOCTOR-" + HOME))).as(path).containsOnly(admin);
        }
    }

    @Test
    @DisplayName("본인은 내 정보에서 원문을 보고 고칠 수 있으며 다른 직원의 정보는 고치지 못한다")
    void ownProfileStaysReadableAndEditable() throws Exception {
        // given
        long doctor = doctorWithContact();
        JsonNode before = call("DOCTOR", HOME, "GET", "/api/users/me", 200, null);

        // when
        call("DOCTOR", HOME, "PUT", "/api/users/" + doctor, 200, Map.of("telNum", "010-6200-9911", "address", "서울시 중구 세종대로 99"));
        int others = status("NURSE", HOME, "PUT", "/api/users/" + doctor, Map.of("telNum", "010-6200-1234"));
        JsonNode after = call("DOCTOR", HOME, "GET", "/api/users/me", 200, null);

        // then
        assertThat(List.of(before.path("telNum").asText(), before.path("email").asText(), before.path("address").asText(), before.path("loginId").asText()))
                .containsExactly("01062007788", "clinic.room@example.com", "서울시 중구 세종대로 77", "DOCTOR-" + HOME);
        assertThat(others).isEqualTo(403);
        assertThat(List.of(after.path("telNum").asText(), after.path("email").asText(), after.path("address").asText()))
                .containsExactly("01062009911", "clinic.room@example.com", "서울시 중구 세종대로 99");
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS(' ', email, tel_num) FROM `user` WHERE id = ?", String.class, doctor))
                .doesNotContain("9911").doesNotContain("clinic");
    }

    @Test
    @DisplayName("직원 관리 권한이 있는 원무의 직원 목록에는 아이디가 있고 주소와 생년월일은 없다")
    void staffManagerListHidesAddressAndBirth() throws Exception {
        // given
        doctorWithContact();
        long manager = idOf("STAFF", HOME);
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, granted_by, granted_at, grant_reason, active_marker) "
                + "VALUES (?, ?, 'STAFF_MANAGE', ?, NOW(6), '운영 담당', 1)", HOME, manager, idOf("ADMIN", HOME));

        try {
            // when
            String staff = body("STAFF", HOME, "GET", "/api/users?page=0&size=50", 200, null);
            long doctor = idOf("DOCTOR", HOME);
            long department = jdbc.queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, doctor);
            JsonNode moved = call("STAFF", HOME, "PUT", "/api/users/" + doctor + "/department", 200, Map.of("departmentId", department));
            String admin = body("ADMIN", HOME, "GET", "/api/users?page=0&size=50", 200, null);

            // then
            assertThat(staff).contains("DOCTOR-" + HOME).contains("*******7788")
                    .doesNotContain("01062007788").doesNotContain("clinic.room").doesNotContain("세종대로 77").doesNotContain("1979-03-04");
            assertThat(List.of(moved.path("address").isNull(), moved.path("birth").isNull())).containsOnly(true);
            assertThat(moved.path("telNum").asText()).isEqualTo("*******7788");
            assertThat(admin).contains("DOCTOR-" + HOME).contains("01062007788").contains("clinic.room").contains("세종대로 77").contains("1979-03-04");
        } finally {
            jdbc.update("DELETE FROM finance_permission_grant WHERE user_id = ? AND permission = 'STAFF_MANAGE'", manager);
        }
    }

    @Test
    @DisplayName("가입 승인 대기 목록은 권한이 있는 원무에게 연락처를 가려 주고 다른 역할과 다른 병원에는 주지 않는다")
    void waitlistFollowsRole() throws Exception {
        // given
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                + "SELECT 'waiting-staff', '한도윤', 'unusable', 'WAIT', 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'", HOME);
        long waiting = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = 'waiting-staff'", Long.class);
        call("ADMIN", HOME, "PUT", "/api/users/" + waiting, 200, Map.of("email", "waiting.room@example.com", "telNum", "010-6200-4455"));
        jdbc.update("UPDATE `user` SET account_status = 'WAITING_APPROVAL' WHERE id = ?", waiting);
        String path = "/api/users/approved/waitlist";
        List<Integer> refused = new java.util.ArrayList<>();
        for (String role : List.of("STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS")) {
            refused.add(status(role, HOME, "GET", path, null));
        }
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, granted_by, granted_at, grant_reason, active_marker) "
                + "VALUES (?, ?, 'STAFF_MANAGE', ?, NOW(6), '운영 담당', 1)", HOME, idOf("STAFF", HOME), idOf("ADMIN", HOME));

        try {
            // when
            String staff = body("STAFF", HOME, "GET", path, 200, null);
            String admin = body("ADMIN", HOME, "GET", path, 200, null);
            String foreign = body("ADMIN", OTHER, "GET", path, 200, null);

            // then
            assertThat(refused).containsOnly(403);
            assertThat(staff).contains("한도윤").contains("waiting-staff").contains("*******4455").contains("wa***@example.com")
                    .doesNotContain("01062004455").doesNotContain("waiting.room");
            assertThat(admin).contains("01062004455").contains("waiting.room@example.com");
            assertThat(foreign).doesNotContain("한도윤");
        } finally {
            jdbc.update("DELETE FROM finance_permission_grant WHERE user_id = ? AND permission = 'STAFF_MANAGE'", idOf("STAFF", HOME));
            jdbc.update("DELETE FROM `user` WHERE id = ?", waiting);
        }
    }

    @Test
    @DisplayName("옛 길이의 이메일 칸에 업그레이드를 두 번 실행해도 저장된 암호문이 그대로이고 그 뒤에는 100자까지 저장되고 101자는 거절된다")
    void contractEmailUpgradeKeepsValues() throws Exception {
        // given
        String before = "m".repeat(35) + "@example.com";
        String longest = "m".repeat(88) + "@example.com";
        jdbc.execute("ALTER TABLE contract MODIFY COLUMN contract_manager_email VARCHAR(100) NULL");
        call("ADMIN", HOME, "POST", "/api/contract/create", 201, contractWithEmail(8101, before));
        String rows = "SELECT CONCAT_WS('|', contract_code, contract_name, COALESCE(contract_manager_email, '없음'), last_modified_date) FROM contract ORDER BY contract_code";
        List<String> stored = jdbc.queryForList(rows, String.class);

        // when
        for (int run = 0; run < 2; run++) {
            try (Connection connection = MYSQL.adminConnection()) {
                ScriptUtils.executeSqlScript(connection, new EncodedResource(
                        new FileSystemResource(MigrationSql.upgrade("widen_contract_manager_email")), StandardCharsets.UTF_8));
            }
        }
        List<String> upgraded = jdbc.queryForList(rows, String.class);
        call("ADMIN", HOME, "POST", "/api/contract/create", 201, contractWithEmail(8102, longest));
        int tooLong = status("ADMIN", HOME, "POST", "/api/contract/create", contractWithEmail(8103, "m" + longest));

        // then
        assertThat(upgraded).isEqualTo(stored);
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS('|', column_type, is_nullable) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'contract' AND column_name = 'contract_manager_email'", String.class)).isEqualTo("varchar(500)|YES");
        assertThat(call("ADMIN", HOME, "GET", "/api/contract/8101", 200, null).path("data").path("contractManagerEmail").asText()).isEqualTo(before);
        assertThat(call("ADMIN", HOME, "GET", "/api/contract/8102", 200, null).path("data").path("contractManagerEmail").asText()).isEqualTo(longest);
        assertThat(tooLong).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM contract WHERE contract_code = 8103", Integer.class)).isZero();
    }

    private static Map<String, Object> contractWithEmail(long code, String email) {
        return Map.of("contractCode", code, "contractName", "누리상사" + code, "contractRelationship", "기업", "contractDiscount", 10,
                "contractManager", "남도현", "contractManagerEmail", email);
    }

    private long doctorWithContact() throws Exception {
        long doctor = idOf("DOCTOR", HOME);
        call("ADMIN", HOME, "PUT", "/api/users/" + doctor, 200, Map.of("email", "clinic.room@example.com", "telNum", "010-6200-7788",
                "address", "서울시 중구 세종대로 77"));
        jdbc.update("UPDATE `user` SET birth = '1979-03-04' WHERE id = ?", doctor);
        return doctor;
    }

    private String contractRow(long code) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', intt_cd, contract_name, contract_relationship, contract_discount, contract_manager, contract_status) "
                + "FROM contract WHERE contract_code = ?", String.class, code);
    }

    @Autowired
    private com.sleekydz86.domain.patient.service.PatientService patients;

    @Test
    @DisplayName("환자와 검사 결과와 혈액형과 병원 정보를 등록하고 고치고 지우면 누가 무엇을 바꿨는지 남고 바뀐 값의 원문은 남지 않는다")
    void changesAreRecordedWithoutValues() throws Exception {
        // given
        long doctor = idOf("DOCTOR", HOME);
        long admin = idOf("ADMIN", HOME);
        long patient = patient(null);
        long treatment = added("INSERT INTO treatments (intt_cd, treatment_date, treatment_status, treatment_type, patient_no, treatment_doc) "
                + "VALUES ('T001', '2026-12-03 09:30:00', 'IN_PROGRESS', 'OUTPATIENT', ?, ?)", patient, doctor);
        long examination = added("INSERT INTO examination (intt_cd, examination_location, examination_name, examination_price, examination_type) "
                + "VALUES ('T001', '2층 검사실', '혈액형 검사', 5000, '혈액')");

        // when
        call("DOCTOR", HOME, "PUT", "/api/patient/" + patient, 200, Map.of("patientAddress", "부산시 해운대구 달맞이길 7", "patientTel", "010-7777-1234"));
        long result = call("DOCTOR", HOME, "POST", "/api/examination/result/register", 201, Map.of("examinationId", examination, "patientNo", patient,
                "treatmentId", treatment, "examinationDate", "2026-12-03", "examinationResult", "소견 없음", "examinationNormal", true))
                .path("data").path("examinationResultId").asLong();
        call("DOCTOR", HOME, "PUT", "/api/examination/result/" + result, 200, Map.of("examinationResult", "재검 필요"));
        long blood = call("DOCTOR", HOME, "POST", "/api/examination/blood-bank/register", 201, Map.of("examinationId", examination, "patientNo", patient,
                "treatmentId", treatment, "userId", doctor, "examinationTime", "2026-12-03T10:00:00", "bloodType", "A+"))
                .path("data").path("bloodBankId").asLong();
        call("DOCTOR", HOME, "PUT", "/api/examination/blood-bank/" + blood, 200, Map.of("bloodType", "O+"));
        long hospital = call("ADMIN", HOME, "POST", "/api/institutions", 200, Map.of("institutionCode", "T077", "institutionName", "나래병원"))
                .path("institutionId").asLong();
        call("ADMIN", HOME, "PUT", "/api/institutions/" + hospital, 200, Map.of("institutionTel", "02-777-1234"));
        added("INSERT INTO institution_department (institution_id, department_id, is_active) SELECT " + hospital + ", id, 1 FROM department WHERE department_code = 'INTERNAL'");
        call("ADMIN", HOME, "DELETE", "/api/institutions/" + hospital, 204, null);
        long removed = patient(null);
        call("ADMIN", HOME, "DELETE", "/api/patient/" + removed, 204, null);

        // then
        assertThat(changesOf("Patient", patient)).containsExactly("CREATE|" + idOf("STAFF", HOME) + "|", "UPDATE|" + doctor + "|{\"changed\":[\"연락처\",\"주소\"]}");
        assertThat(changesOf("ExaminationResult", result)).containsExactly("CREATE|" + doctor + "|", "UPDATE|" + doctor + "|{\"changed\":[\"결과\"]}");
        assertThat(changesOf("BloodBank", blood)).containsExactly("CREATE|" + doctor + "|", "UPDATE|" + doctor + "|{\"changed\":[\"혈액형\"]}");
        assertThat(changesOf("Institution", hospital)).containsExactly("CREATE|" + admin + "|", "UPDATE|" + admin + "|{\"changed\":[\"전화\"]}", "DELETE|" + admin + "|");
        assertThat(changesOf("Patient", removed)).last().isEqualTo("DELETE|" + admin + "|");
    }

    @Test
    @DisplayName("변경 기록을 남기지 못하면 환자 정보 수정도 되돌아간다")
    void patientChangeIsUndoneWithoutRecord() throws Exception {
        // given
        long patient = patient("서울시 강남구 테헤란로 123");
        String before = jdbc.queryForObject("SELECT patient_address FROM patient WHERE patient_no = ?", String.class, patient);
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of(HOME));
        com.sleekydz86.core.tenant.TenantContext.setTenantId(HOME);

        // when
        Throwable thrown;
        try {
            var request = json.readValue("{\"patientAddress\":\"부산시 해운대구\"}", com.sleekydz86.domain.patient.dto.PatientUpdateRequest.class);
            thrown = org.assertj.core.api.Assertions.catchThrowable(() -> patients.updatePatient(null, patient, request));
        } finally {
            com.sleekydz86.core.tenant.TenantContext.clear();
        }

        // then
        assertThat(thrown).hasStackTraceContaining("사용자 ID는 필수");
        assertThat(jdbc.queryForObject("SELECT patient_address FROM patient WHERE patient_no = ?", String.class, patient)).isEqualTo(before);
        assertThat(changesOf("Patient", patient)).hasSize(2);
    }

    private List<String> changesOf(String kind, long id) {
        return jdbc.queryForList("SELECT CONCAT(action_type, '|', user_id, '|', COALESCE(after_data, '')) FROM audit_log "
                + "WHERE entity_type = ? AND entity_id = ? AND action_type <> 'READ' ORDER BY id", String.class, kind, String.valueOf(id));
    }

    @Test
    @DisplayName("로그인하지 않았거나 토큰이 맞지 않으면 모두 401 이고 어떤 토큰이 잘못됐는지에 맞는 안내 머리글을 붙인다")
    void missingOrWrongTokenIsUnauthorized() throws Exception {
        // given
        long patient = patient("서울시 중구 1");
        String path = "/api/patient/" + patient;
        String valid = tokenOf("STAFF", HOME);
        String revoked = tokenOf("STAFF", HOME);
        revocations.revokeSession(idOf("STAFF", HOME), jwtUtil.parseAccessToken(revoked).getSessionId());
        java.security.Key key = (java.security.Key) org.springframework.test.util.ReflectionTestUtils.getField(jwtUtil, "key");
        String expired = io.jsonwebtoken.Jwts.builder().setSubject(String.valueOf(idOf("STAFF", HOME))).claim("role", "STAFF").claim("inttCd", HOME)
                .setExpiration(new java.util.Date(System.currentTimeMillis() - 1000)).signWith(key).compact();
        Map<String, String> wrong = new java.util.LinkedHashMap<>();
        wrong.put("모양이 다른 토큰", "Bearer wrong.token.value");
        wrong.put("다른 인증 방식", "Basic c3RhZmY6cHc=");
        wrong.put("서명을 고친 토큰", "Bearer " + valid.substring(0, valid.length() - 6) + "AAAAAA");
        wrong.put("만료 토큰", "Bearer " + expired);
        wrong.put("폐기 토큰", "Bearer " + revoked);
        wrong.put("갱신 토큰", "Bearer " + jwtUtil.generateRefreshToken(idOf("STAFF", HOME), HOME).getValue());

        // when
        Map<String, HttpResponse<String>> missing = new java.util.LinkedHashMap<>();
        missing.put("토큰 없음", anonymous("GET", path, null));
        missing.put("등록 요청", anonymous("POST", "/api/patient/register", null));
        missing.put("로그아웃", anonymous("POST", "/api/auth/logout", null));
        missing.put("FHIR", anonymous("GET", "/fhir/Patient/" + patient, null));
        Map<String, HttpResponse<String>> refused = new java.util.LinkedHashMap<>();
        for (var each : wrong.entrySet()) {
            refused.put(each.getKey(), anonymous("GET", path, each.getValue()));
        }

        // then
        missing.forEach((name, answer) -> {
            assertThat(answer.statusCode()).as(name).isEqualTo(401);
            assertThat(answer.headers().allValues("WWW-Authenticate")).as(name).containsExactly("Bearer");
        });
        refused.forEach((name, answer) -> {
            assertThat(answer.statusCode()).as(name).isEqualTo(401);
            assertThat(answer.headers().allValues("WWW-Authenticate")).as(name).containsExactly("Bearer error=\"invalid_token\"");
        });
        for (HttpResponse<String> answer : java.util.stream.Stream.concat(missing.values().stream(), refused.values().stream()).toList()) {
            JsonNode body = json.readTree(answer.body());
            assertThat(body.fieldNames()).toIterable().containsExactlyInAnyOrder("status", "message", "errorCode", "timestamp", "path");
            assertThat(body.path("status").asInt()).isEqualTo(401);
        }
        assertThat(status("STAFF", HOME, "GET", path, null)).isEqualTo(200);
    }

    @Test
    @DisplayName("로그인한 직원의 권한 부족은 403 이고 다른 병원 자료는 있는지 알리지 않는 404 이며 공개 주소는 그대로 열려 있다")
    void forbiddenAndHiddenAndPublicStay() throws Exception {
        // given
        long patient = patient("서울시 중구 2");

        // when
        HttpResponse<String> role = exchange("NURSE", HOME, "GET", "/api/qualification/patient/" + patient, null);
        HttpResponse<String> business = exchange("PHARMACIST", HOME, "GET", "/api/disability/read/" + patient, null);
        HttpResponse<String> other = exchange("STAFF", OTHER, "GET", "/api/patient/" + patient, null);
        HttpResponse<String> none = exchange("STAFF", OTHER, "GET", "/api/patient/99999999", null);
        HttpResponse<String> inviteCheck = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api/auth/invite/check"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"inviteCode\":\"ABCDEFGHJKMN\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> login = login("STAFF-" + HOME, "wrong-password");

        // then
        for (HttpResponse<String> answer : List.of(role, business)) {
            assertThat(answer.statusCode()).isEqualTo(403);
            assertThat(answer.headers().firstValue("WWW-Authenticate")).isEmpty();
            assertThat(json.readTree(answer.body()).path("status").asInt()).isEqualTo(403);
            assertThat(answer.body()).doesNotContain("Exception").doesNotContain("trace");
        }
        HttpResponse<String> rejected = exchange("STAFF", HOME, "GET", "/api/patient;page=1", null);
        assertThat(rejected.statusCode()).as("보안 단계에서 막은 주소").isEqualTo(400);
        assertThat(rejected.body()).doesNotContain("Exception").doesNotContain("trace").doesNotContain("org.springframework");
        assertThat(List.of(other.statusCode(), none.statusCode())).containsOnly(404);
        assertThat(json.readTree(other.body()).path("errorCode")).isEqualTo(json.readTree(none.body()).path("errorCode"));
        assertThat(inviteCheck.statusCode()).as("로그인 없이 쓰는 초대코드 확인").isEqualTo(400);
        assertThat(json.readTree(inviteCheck.body()).path("errorCode").asText()).as("초대코드가 없어서 거절").isEqualTo("BUSINESS_ERROR");
        assertThat(anonymous("GET", "/api/departments/all", null).statusCode()).as("보안 단계는 열어 두었지만 처리하는 기능이 없는 주소").isEqualTo(400);
        assertThat(anonymous("POST", "/api/auth/refresh", null).statusCode()).as("본문 없는 갱신 요청은 서버 오류가 아니라 잘못된 요청이다").isEqualTo(400);
        assertThat(login.statusCode()).isEqualTo(401);
        assertThat(login.headers().allValues("WWW-Authenticate")).containsExactly("Bearer");
    }

    private String tokenOf(String role, String institution) {
        return jwtUtil.generateAccessToken(idOf(role, institution), role, institution).getValue();
    }

    private HttpResponse<String> login(String id, String password) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("loginId", id, "password", password)))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> anonymous(String method, String path, String authorization) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("없는 주소는 404 로 답하고 로그인과 권한 거절과 서버 내부 오류의 응답은 그대로다")
    void unknownAddressIsNotServerError() throws Exception {
        // given
        String unknown = "/api/no-such-address";
        HttpRequest noToken = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + unknown)).build();
        HttpRequest badToken = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + unknown))
                .header("Authorization", "Bearer wrong.token.value").build();

        // when
        JsonNode get = call("STAFF", HOME, "GET", unknown + "?rrn=900302-1234567", 404, null);
        JsonNode post = call("STAFF", HOME, "POST", unknown, 404, Map.of("name", "한서윤"));

        // then
        for (JsonNode answer : List.of(get, post)) {
            assertThat(answer.fieldNames()).toIterable().containsExactlyInAnyOrder("status", "message", "errorCode", "timestamp", "path");
            assertThat(answer.path("status").asInt()).isEqualTo(404);
            assertThat(answer.path("errorCode").asText()).isEqualTo("NOT_FOUND");
            assertThat(answer.path("path").asText()).isEqualTo(unknown);
            assertThat(answer.toString()).doesNotContain("900302").doesNotContain("한서윤").doesNotContain("Exception");
        }
        assertThat(client.send(noToken, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        assertThat(client.send(badToken, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        assertThat(status("NURSE", HOME, "GET", "/api/qualification/patient/1", null)).isEqualTo(403);
        assertThat(status("STAFF", HOME, "GET", "/api/holiday/year/2026", null)).isEqualTo(200);
        jdbc.execute("RENAME TABLE holiday TO holiday_away");
        try {
            assertThat(call("STAFF", HOME, "GET", "/api/holiday/year/2026", 500, null).path("errorCode").asText())
                    .isEqualTo("INTERNAL_SERVER_ERROR");
        } finally {
            jdbc.execute("RENAME TABLE holiday_away TO holiday");
        }
    }

    private long patient(String address) throws Exception {
        return patient(address, null);
    }

    private long patient(String address, String passport) throws Exception {
        sequence++;
        Map<String, Object> request = new java.util.HashMap<>(Map.of("patientName", "남도현", "patientRrn", String.format("001300-%07d", 9_000_800 + sequence),
                "patientGender", "F", "patientBirth", "1988-02-02", "patientEmail", "gap" + sequence + "@example.com",
                "patientTel", String.format("010-0000-%04d", 8000 + sequence), "patientForeign", passport == null ? "N" : "Y"));
        if (passport != null) {
            request.put("patientPassport", passport);
        }
        long patient = call("STAFF", HOME, "POST", "/api/patient/register", 201, request).path("patientNo").asLong();
        if (address != null) {
            call("DOCTOR", HOME, "PUT", "/api/patient/" + patient, 200, Map.of("patientAddress", address));
        }
        return patient;
    }

    private long equipment(String name) throws Exception {
        call("STAFF", HOME, "POST", "/api/equipment/register", 201, Map.of("equipmentName", name, "equipmentProductNumber", "SN-" + name,
                "equipmentManufacturer", "한빛의료기", "equipmentLocation", "2층 검사실", "equipmentState", "AVAILABLE"));
        return jdbc.queryForObject("SELECT equipment_id FROM equipment WHERE equipment_name = ?", Long.class, name);
    }

    private long journal(long equipment, Long user, String date, String result) throws Exception {
        return call("NURSE", HOME, "POST", "/api/equipment/journal/register", 201, Map.of("equipmentId", equipment, "userId", user,
                "equipmentInspectionDate", date, "equipmentInspectionResult", result)).path("data").path("equipmentJournalId").asLong();
    }

    private static Map<String, Object> disability(long patient) {
        return Map.of("patientNo", patient, "disabilityGrade", "3급", "disabilityType", "지체", "disabilityDeviceYN", "Y", "disabilityDeviceType", "휠체어");
    }

    private static byte[] careFile() throws Exception {
        try (var stream = ReferenceDataHttpMySqlTest.class.getResourceAsStream(CARE_FILE)) {
            return stream.readAllBytes();
        }
    }

    private Long idOf(String role, String institution) {
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, role + "-" + institution);
    }

    private int upload(String role, byte[] file) throws Exception {
        return upload(role, "/api/disability/care-institution/import", file);
    }

    private int upload(String role, String path, byte[] file) throws Exception {
        String mark = "care-file-boundary";
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        body.write(("--" + mark + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"care.csv\"\r\nContent-Type: text/csv\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write(file);
        body.write(("\r\n--" + mark + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return client.send(request(role, HOME, path)
                .header("Content-Type", "multipart/form-data; boundary=" + mark)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private JsonNode call(String role, String institution, String method, String path, int status, Object body) throws Exception {
        String shown = body(role, institution, method, path, status, body);
        return shown.isBlank() ? json.createObjectNode() : json.readTree(shown);
    }

    private String body(String role, String institution, String method, String path, int status, Object body) throws Exception {
        HttpResponse<String> response = exchange(role, institution, method, path, body);
        assertThat(response.statusCode()).as(role + " " + institution + " " + method + " " + path + " " + response.body()).isEqualTo(status);
        return response.body();
    }

    private int status(String role, String institution, String method, String path, Object body) throws Exception {
        return exchange(role, institution, method, path, body).statusCode();
    }

    private HttpResponse<String> exchange(String role, String institution, String method, String path, Object body) throws Exception {
        HttpRequest.BodyPublisher content = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        return client.send(request(role, institution, path).header("Content-Type", "application/json").method(method, content).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String role, String institution, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + jwtUtil.generateAccessToken(idOf(role, institution), role, institution).getValue());
    }
}
