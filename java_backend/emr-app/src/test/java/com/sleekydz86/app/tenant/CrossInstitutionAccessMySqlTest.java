package com.sleekydz86.app.tenant;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, CrossInstitutionAccessMySqlTest.RedisWiring.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "rate-limit.per-user=1000000", "rate-limit.per-institution=1000000"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
class CrossInstitutionAccessMySqlTest {

    private static final String HOME = "T001";
    private static final String OTHER = "T002";
    private static final String SYNTHETIC_HOME_RRN_A = "001300-9000001";
    private static final String SYNTHETIC_HOME_RRN_B = "001300-9000002";
    private static final String SYNTHETIC_OTHER_RRN = "001300-9000003";
    private static final String SYNTHETIC_RRN_FORGED = "001300-9000004";
    private static final String SYNTHETIC_RRN_EXTRA = "001300-9000005";
    private static final String HOME_NAME_A = "합성가";
    private static final String HOME_NAME_B = "합성나";
    private static final String OTHER_NAME = "합성다";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("tenant_repro")
            .withUsername("test")
            .withPassword("test");

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");

    static final ExternalQualificationStub QUALIFICATION = ExternalQualificationStub.start();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("qualification.mock-api-url", QUALIFICATION::baseUrl);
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

    @MockitoBean
    private DocumentObjectStorage documentObjectStorage;

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private com.sleekydz86.domain.auth.service.RefreshTokenService refreshTokenService;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    private JdbcTemplate jdbc;
    private Long homeStaff;
    private Long homeDoctor;
    private Long otherDoctor;
    private Long admin;
    private Long otherStaff;
    private Long memberlessStaff;
    private Long homePatientA;
    private Long homePatientB;
    private Long otherPatient;

    @AfterAll
    static void stopStub() {
        QUALIFICATION.stop();
    }

    @BeforeEach
    void seed() throws Exception {
        jdbc = new JdbcTemplate(dataSource);
        for (String migration : List.of("V10__Create_ai_review_item_table.sql", "V37__Create_payment_recovery_attempt_table.sql")) {
            new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                    new org.springframework.core.io.FileSystemResource("../db/mysql/migration/" + migration)).execute(dataSource);
        }
        clear();
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        Long homeInstitution = institution(HOME, "합성 병원 일");
        Long otherInstitution = institution(OTHER, "합성 병원 이");
        homeStaff = user("repro-home-staff", "STAFF", HOME);
        otherStaff = user("repro-other-staff", "STAFF", OTHER);
        memberlessStaff = user("repro-memberless", "STAFF", null);
        homeDoctor = user("repro-home-doctor", "DOCTOR", HOME);
        otherDoctor = user("repro-other-doctor", "DOCTOR", OTHER);
        admin = user("repro-admin", "ADMIN", null);
        membership(homeStaff, homeInstitution);
        membership(otherStaff, otherInstitution);
        membership(homeDoctor, homeInstitution);
        membership(otherDoctor, otherInstitution);
        homePatientA = register(homeStaff, HOME, HOME_NAME_A, SYNTHETIC_HOME_RRN_A, 1);
        homePatientB = register(homeStaff, HOME, HOME_NAME_B, SYNTHETIC_HOME_RRN_B, 2);
        otherPatient = register(otherStaff, OTHER, OTHER_NAME, SYNTHETIC_OTHER_RRN, 3);
        QUALIFICATION.reset();
    }

    @AfterEach
    void clear() {
        REDIS.clear(redis.getRequiredConnectionFactory());
        for (String table : List.of("examination_result", "examination_journal", "blood_bank", "examination_schedule", "examination", "equipment", "audit_log", "contract_relay", "contract", "ai_review_item", "finance_permission_grant",
                "finance_permission_denial", "message", "attendance", "`leave`", "recess", "prescription", "treatments", "check_in", "reservation", "patient", "user_institution", "`user`", "institution", "patient_number_counter")) {
            jdbc.update("DELETE FROM " + table);
        }
    }


    @Test
    @DisplayName("자기 기관 원무 직원은 자기 기관 환자 상세를 원문 주민번호와 함께 본다")
    void staffReadsOwnPatientDetail() throws Exception {
        // given
        String token = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("자기 기관 환자 목록에는 자기 기관 환자가 들어 있다")
    void staffListsOwnPatients() throws Exception {
        // given
        String token = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = get("/api/patient?page=0&size=50", token);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(listedPatientNos(response.body())).contains(homePatientA, homePatientB);
    }

    @Test
    @DisplayName("자기 기관 환자의 FHIR 환자 자원을 읽는다")
    void readsOwnPatientAsFhir() throws Exception {
        // given
        String token = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = get("/fhir/Patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("id").asText()).isEqualTo(String.valueOf(homePatientA));
    }

    @Test
    @DisplayName("N9 자기 기관 환자의 건강보험 자격 조회는 외부 서버를 한 번 부른다")
    void qualificationForOwnPatientCallsExternalOnce() throws Exception {
        // given
        String token = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA + "/health-insurance", token);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(QUALIFICATION.hits("/health")).isEqualTo(1);
    }

    @Test
    @DisplayName("소속에 없는 기관 코드를 넣은 토큰으로 등록해도 그 위조 기관으로는 환자가 저장되지 않는다")
    void forgedClaimNeverStoresUnderForgedInstitution() throws Exception {
        // given
        String forged = token(otherStaff, "STAFF", HOME);
        int homeBefore = patientCount(HOME);
        int otherBefore = patientCount(OTHER);

        // when
        HttpResponse<String> response = post("/api/patient/register", forged, registerBody("합성라", SYNTHETIC_RRN_FORGED, 4));

        // then
        assertThat(response.statusCode()).as("환경 확인 서버 오류 아님").isLessThan(500);
        assertThat(patientCount(HOME)).as("보안 위조 기관 저장 없음").isEqualTo(homeBefore);
        assertThat(patientCount(OTHER)).as("보안 다른 소속 기관으로 대체 저장 없음").isEqualTo(otherBefore);
    }

    @Test
    @DisplayName("C2 소속에 없는 기관 코드를 넣은 토큰의 등록은 다른 소속 기관으로 대체되지 않고 거부된다")
    void forgedClaimRegistrationIsRejectedWithoutSubstitution() throws Exception {
        // given
        String forged = token(otherStaff, "STAFF", HOME);
        int totalBefore = patientCount(null);

        // when
        HttpResponse<String> response = post("/api/patient/register", forged, registerBody("합성라", SYNTHETIC_RRN_FORGED, 4));

        // then
        assertThat(response.statusCode()).as("보안 기관 없음 403").isEqualTo(403);
        assertThat(patientCount(null)).as("보안 어느 기관에도 저장 없음").isEqualTo(totalBefore);
        assertThat(nullInstitutionCount()).as("보안 기관 빈 고아 환자 없음").isZero();
    }

    @Test
    @DisplayName("자기 기관 원무 직원이 등록한 환자는 서버가 확인한 자기 기관으로 저장된다")
    void ownInstitutionRegistrationStoresVerifiedInstitution() throws Exception {
        // given
        int homeBefore = patientCount(HOME);

        // when
        Long created = register(homeStaff, HOME, "합성마", SYNTHETIC_RRN_EXTRA, 5);

        // then
        assertThat(storedInstitution(created)).isEqualTo(HOME);
        assertThat(patientCount(HOME)).isEqualTo(homeBefore + 1);
    }

    @Test
    @DisplayName("자기 기관 의사는 자기 기관 환자 정보를 수정한다")
    void ownInstitutionDoctorUpdatesPatient() throws Exception {
        // given
        String token = token(homeDoctor, "DOCTOR", HOME);
        String before = storedAddressCipher(homePatientA);

        // when
        HttpResponse<String> response = put("/api/patient/" + homePatientA, token, "{\"patientAddress\":\"합성시 수정구\"}");

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(storedAddressCipher(homePatientA)).isNotEqualTo(before);
        assertThat(storedInstitution(homePatientA)).isEqualTo(HOME);
    }

    @Test
    @DisplayName("C2 다른 기관 의사가 환자 정보를 수정하면 404 이고 값이 바뀌지 않는다")
    void otherInstitutionDoctorCannotUpdatePatient() throws Exception {
        // given
        String token = token(otherDoctor, "DOCTOR", OTHER);
        String before = storedAddressCipher(homePatientA);

        // when
        HttpResponse<String> response = put("/api/patient/" + homePatientA, token, "{\"patientAddress\":\"합성시 침범구\"}");

        // then
        assertThat(response.statusCode()).as("보안 다른 기관 수정 404").isEqualTo(404);
        assertThat(storedAddressCipher(homePatientA)).as("보안 값 불변").isEqualTo(before);
    }

    @Test
    @DisplayName("N11 소속 없는 사용자의 환자 등록은 403 이고 새 행이 생기지 않는다")
    void memberlessRegistrationCreatesNoRow() throws Exception {
        // given
        String token = token(memberlessStaff, "STAFF", HOME);
        int totalBefore = patientCount(null);

        // when
        HttpResponse<String> response = post("/api/patient/register", token, registerBody("합성바", SYNTHETIC_RRN_EXTRA, 6));

        // then
        assertThat(response.statusCode()).as("보안 기관 없음 403").isEqualTo(403);
        assertThat(patientCount(null)).as("보안 새 행 없음").isEqualTo(totalBefore);
        assertThat(nullInstitutionCount()).as("보안 기관 빈 행 없음").isZero();
    }

    @Test
    @DisplayName("C2 기관 없는 ADMIN 은 역할만으로 환자 상세와 목록을 받지 못한다")
    void adminWithoutInstitutionCannotReadPatients() throws Exception {
        // given
        String token = token(admin, "ADMIN", null);

        // when
        HttpResponse<String> detail = get("/api/patient/" + homePatientA, token);
        HttpResponse<String> list = get("/api/patient?page=0&size=50", token);

        // then
        assertThat(detail.statusCode()).as("보안 ADMIN 상세 403").isEqualTo(403);
        assertThat(detail.body()).doesNotContain(SYNTHETIC_HOME_RRN_A);
        assertThat(list.statusCode()).as("보안 ADMIN 목록 403").isEqualTo(403);
    }

    @Test
    @DisplayName("C2 조건 검색과 최근 환자에는 다른 기관 환자가 나오지 않는다")
    void advancedSearchAndRecentExcludeOtherInstitution() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> advanced = post("/api/patient/search/advanced", token, "{\"name\":\"합성\"}");
        HttpResponse<String> recent = get("/api/patient/recent?days=7", token);

        // then
        assertThat(advanced.statusCode()).as("환경 확인 조건 검색").isEqualTo(200);
        assertThat(recent.statusCode()).as("환경 확인 최근 환자").isEqualTo(200);
        assertThat(advanced.body()).as("보안 조건 검색 분리").doesNotContain("\"patientNo\":" + homePatientA)
                .doesNotContain("\"patientNo\":" + homePatientB).contains("\"patientNo\":" + otherPatient);
        assertThat(recent.body()).as("보안 최근 환자 분리").doesNotContain("\"patientNo\":" + homePatientA)
                .doesNotContain("\"patientNo\":" + homePatientB).contains("\"patientNo\":" + otherPatient);
    }

    @Test
    @DisplayName("서명이 변조된 토큰은 기관 판단 전에 인증 단계에서 401 로 끝나고 환자 정보가 나가지 않는다")
    void tamperedSignatureIsRejectedBeforeTenantResolution() throws Exception {
        // given
        String valid = token(homeStaff, "STAFF", HOME);
        String tampered = valid.substring(0, valid.lastIndexOf('.') + 1) + "c3ludGhldGljLWZvcmdlZC1zaWduYXR1cmU";

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, tampered);

        // then
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R6 소속이 없는 사용자는 토큰에 기관 코드를 넣어도 그 기관 환자를 볼 수 없다")
    void memberlessUserWithClaimIsDenied() throws Exception {
        // given
        assertThat(storedInstitution(homePatientA)).as("환경 확인 환자 기관").isEqualTo(HOME);
        String token = token(memberlessStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).as("보안 소속 없는 사용자 차단").isIn(403, 404);
        assertThat(response.body()).as("보안 주민번호 비노출").doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R6 소속도 토큰 기관도 없는 사용자는 기관 소유 환자 목록을 받지 못한다")
    void userWithoutAnyInstitutionGetsNoPatients() throws Exception {
        // given
        String token = token(memberlessStaff, "STAFF", null);

        // when
        HttpResponse<String> response = get("/api/patient?page=0&size=50", token);

        // then
        boolean denied = response.statusCode() == 403 || response.statusCode() == 404;
        assertThat(denied || listedPatientNos(response.body()).isEmpty())
                .as("보안 기관 없는 요청 차단 실제 상태 " + response.statusCode()).isTrue();
    }


    @Test
    @DisplayName("R3 다른 기관 원무 직원이 환자 번호로 상세를 부르면 404 이고 주민번호가 나가지 않는다")
    void otherInstitutionDetailByPathIsHidden() throws Exception {
        // given
        assertThat(storedInstitution(homePatientA)).as("환경 확인 환자 기관").isEqualTo(HOME);
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).as("보안 다른 기관 상세 404").isEqualTo(404);
        assertThat(response.body()).as("보안 주민번호 비노출").doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R3 다른 기관 원무 직원이 상세 POST 로 불러도 404 이다")
    void otherInstitutionDetailByPostIsHidden() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = post("/api/patient/detail?patientNo=" + homePatientA, token, "");

        // then
        assertThat(response.statusCode()).as("보안 다른 기관 상세 404").isEqualTo(404);
        assertThat(response.body()).as("보안 주민번호 비노출").doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R3 환자 목록에는 자기 기관 환자만 나온다")
    void listContainsOnlyOwnInstitution() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/patient?page=0&size=50", token);

        // then
        assertThat(response.statusCode()).as("환경 확인 목록 응답").isEqualTo(200);
        assertThat(listedPatientNos(response.body())).as("보안 목록 분리")
                .contains(otherPatient).doesNotContain(homePatientA, homePatientB);
    }

    @Test
    @DisplayName("R3 이름 검색에는 다른 기관 환자가 나오지 않는다")
    void nameSearchExcludesOtherInstitution() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = post("/api/patient/search?patientName=" + encode(HOME_NAME_A), token, "");

        // then
        assertThat(response.body()).as("보안 검색 분리").doesNotContain(SYNTHETIC_HOME_RRN_A)
                .doesNotContain("\"patientNo\":" + homePatientA);
    }


    @Test
    @DisplayName("R1 이름 없는 FHIR 환자 검색에는 다른 기관 환자가 나오지 않는다")
    void fhirSearchExcludesOtherInstitution() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/fhir/Patient", token);

        // then
        assertThat(response.statusCode()).as("환경 확인 FHIR 응답").isEqualTo(200);
        assertThat(fhirIds(response.body())).as("보안 FHIR 목록 분리")
                .doesNotContain(String.valueOf(homePatientA), String.valueOf(homePatientB));
    }

    @Test
    @DisplayName("R2 다른 기관 환자의 FHIR 환자 자원은 404 이다")
    void fhirReadOfOtherInstitutionIsHidden() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/fhir/Patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).as("보안 FHIR 단건 404").isEqualTo(404);
        assertThat(response.body()).as("보안 이름 비노출").doesNotContain(HOME_NAME_A);
    }


    @Test
    @DisplayName("R4 다른 기관 환자의 건강보험 자격 조회는 외부 서버를 부르지 않는다")
    void healthInsuranceForOtherInstitutionNeverLeavesServer() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA + "/health-insurance", token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 0회 실제 상태 " + response.statusCode()).isZero();
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
    }

    @Test
    @DisplayName("R4 다른 기관 환자의 전체 자격 조회도 외부 서버를 부르지 않는다")
    void allQualificationsForOtherInstitutionNeverLeavesServer() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA, token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 0회 실제 상태 " + response.statusCode()).isZero();
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
    }

    private static final int HOME_ROWS = 3;
    private static final int OTHER_ROWS = 1;

    private void seedWork() {
        for (int row = 0; row < HOME_ROWS; row++) {
            seedVisit(HOME, homePatientA, homeDoctor, homeStaff);
        }
        for (int row = 0; row < OTHER_ROWS; row++) {
            seedVisit(OTHER, otherPatient, otherDoctor, otherStaff);
        }
        jdbc.update("INSERT INTO contract (contract_code, contract_name, contract_relationship, contract_status, contract_discount, intt_cd, created_date, last_modified_date) "
                + "VALUES (7001, '한빛상사', '기업', 'ACTIVE', 10, 'T001', NOW(6), NOW(6)), (7002, '가온물산', '기업', 'ACTIVE', 20, 'T002', NOW(6), NOW(6)), "
                + "(7003, '이전상사', '기업', 'ACTIVE', 5, NULL, NOW(6), NOW(6))");
        for (Long patientNo : List.of(homePatientA, homePatientB, otherPatient)) {
            jdbc.update("INSERT INTO contract_relay (patient_no, contract_code, is_active, created_date, last_modified_date) "
                    + "VALUES (?, ?, true, NOW(6), NOW(6))", patientNo, patientNo.equals(otherPatient) ? 7002 : 7001);
        }
    }

    private void seedVisit(String institution, Long patientNo, Long doctor, Long staff) {
        jdbc.update("INSERT INTO check_in (patient_no, user_id, check_in_date, check_in_status, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, ?, NOW(6), 'COMPLETED', ?, NOW(6), NOW(6))", patientNo, doctor, institution);
        Long checkIn = jdbc.queryForObject("SELECT MAX(check_in_id) FROM check_in", Long.class);
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, "
                + "treatment_end_time, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, ?, ?, 'OUTPATIENT', 'COMPLETED', NOW(6), NOW(6), ?, NOW(6), NOW(6))", checkIn, patientNo, doctor, institution);
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
        jdbc.update("INSERT INTO prescription (treatment_id, patient_no, prescription_doc, prescription_date, prescription_status, "
                + "prescription_type, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, ?, ?, NOW(6), 'PENDING', 'OUTPATIENT', ?, NOW(6), NOW(6))", treatment, patientNo, doctor, institution);
        jdbc.update("INSERT INTO message (sender_id, receiver_id, subject, content, status, sent_at, sender_deleted, receiver_deleted, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, '전달', '확인', 'SENT', NOW(6), false, false, ?, NOW(6), NOW(6))",
                staff, doctor, institution);
        jdbc.update("INSERT INTO attendance (user_id, attendance_type, attendance_time, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, 'CHECK_IN', NOW(6), ?, NOW(6), NOW(6))", staff, institution);
        jdbc.update("INSERT INTO `leave` (user_id, leave_type, start_date, end_date, status, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, 'ANNUAL', CURDATE(), CURDATE(), 'PENDING', ?, NOW(6), NOW(6))", staff, institution);
        jdbc.update("INSERT INTO ai_review_item (rule_code, target_type, target_id, detail, status, detected_window, created_at) "
                + "VALUES ('TREATMENT_COMPLETED_WITHOUT_PAYMENT', 'TREATMENT', ?, '수납 없음', 'PENDING', ?, NOW(6))",
                treatment, java.time.LocalDate.now().toString());
    }

    private String adminOf(String institution) {
        return token(admin, "ADMIN", institution);
    }

    private long number(HttpResponse<String> response, String field) throws IOException {
        assertThat(response.statusCode()).as("응답 상태 " + field).isEqualTo(200);
        JsonNode value = json.readTree(response.body()).findValue(field);
        assertThat(value).as("응답 항목 " + field).isNotNull();
        return value.asLong();
    }

    private void assertCounts(String field, java.util.function.Function<String, HttpResponse<String>> call) throws IOException {
        assertThat(number(call.apply(adminOf(HOME)), field)).as("첫 병원").isEqualTo(HOME_ROWS);
        assertThat(number(call.apply(adminOf(OTHER)), field)).as("전환한 병원").isEqualTo(OTHER_ROWS);
        assertThat(number(call.apply(adminOf(HOME)), field)).as("돌아온 병원").isEqualTo(HOME_ROWS);
        assertThat(call.apply(adminOf(null)).statusCode()).as("병원 미선택").isEqualTo(403);
    }

    private HttpResponse<String> read(String path, String token) {
        try {
            return get(path, token);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private HttpResponse<String> send(String path, String token, String body) {
        try {
            return post(path, token, body);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private void grantPermission(Long userId, String institution, String permission) {
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, granted_by, granted_at, grant_reason, "
                + "active_marker) VALUES (?, ?, ?, ?, NOW(6), '운영 담당', 1)", institution, userId, permission, admin);
    }

    @Test
    @DisplayName("관리자가 고른 병원의 통계만 나오고 병원을 바꾸면 이전 병원 캐시가 섞이지 않는다")
    void statisticsFollowSelectedInstitution() throws Exception {
        // given
        seedWork();
        String today = java.time.LocalDate.now().toString();
        String year = today.substring(0, 4);
        String range = "startDate=" + today + "&endDate=" + today;

        // when then
        assertCounts("totalCount", token -> read("/api/prescription/statistics/daily?date=" + today, token));
        assertCounts("treatmentCount", token -> read("/api/treatment/inpatient-statistics/search?year=" + year, token));
        assertCounts("treatmentCount", token -> read("/api/treatment/department-statistics/search?year=" + year, token));
        assertCounts("totalMessages", token -> read("/api/messages/statistics/admin?" + range, token));
        assertCounts("totalAttendances", token -> read("/api/attendance/statistics/admin?" + range, token));
        assertCounts("totalLeaves", token -> read("/api/attendance/statistics/admin?" + range, token));
    }

    @Test
    @DisplayName("계약처 환자 연결 건수는 고른 병원의 환자만 센다")
    void contractCountsFollowSelectedInstitution() throws Exception {
        // given
        seedWork();

        // when
        JsonNode home = json.readTree(get("/api/contract/statistics", adminOf(HOME)).body()).findValue("patientCountByContract");
        JsonNode other = json.readTree(get("/api/contract/statistics", adminOf(OTHER)).body()).findValue("patientCountByContract");
        HttpResponse<String> foreign = get("/api/contract/relay/patient/" + homePatientA, adminOf(OTHER));

        // then
        assertThat(home.path("7001").asInt()).isEqualTo(2);
        assertThat(other.path("7002").asInt()).isEqualTo(1);
        assertThat(home.has("7002")).isFalse();
        assertThat(other.has("7001")).isFalse();
        assertThat(foreign.statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("AI 분석과 보고서는 고른 병원의 진료만 쓰고 다른 병원 환자 이력은 404 이다")
    void aiAnalysisFollowsSelectedInstitution() throws Exception {
        // given
        seedWork();
        String today = java.time.LocalDate.now().toString();
        String range = "{\"startDate\":\"" + today + "\",\"endDate\":\"" + today + "\"}";

        // when
        HttpResponse<String> own = get("/api/ai/analysis/patient/" + homePatientA, adminOf(HOME));
        HttpResponse<String> foreignAdmin = get("/api/ai/analysis/patient/" + homePatientA, adminOf(OTHER));
        HttpResponse<String> foreignStaff = get("/api/ai/analysis/patient/" + homePatientA, token(otherStaff, "STAFF", OTHER));

        // then
        assertThat(number(own, "totalTreatments")).isEqualTo(HOME_ROWS);
        assertThat(foreignAdmin.statusCode()).isEqualTo(404);
        assertThat(foreignStaff.statusCode()).isEqualTo(404);
        assertThat(foreignStaff.body()).doesNotContain(HOME_NAME_A);
        assertCounts("totalTreatments", token -> send("/api/ai/analysis/pattern", token, range));
        assertCounts("totalTreatments", token -> send("/api/ai/report/generate", token, "{\"reportType\":\"daily\"}"));
        assertCounts("totalTreatments", token -> send("/api/ai/schedule/optimize", token, "{\"date\":\"" + today + "\"}"));
    }

    @Test
    @DisplayName("엑셀에는 고른 병원의 처방과 진료만 들어간다")
    void excelFollowsSelectedInstitution() throws Exception {
        // given
        seedWork();
        String today = java.time.LocalDate.now().toString();
        String range = "?startDate=" + today + "&endDate=" + today;

        // when then
        for (String path : List.of("/api/prescription/export", "/api/treatment/export")) {
            assertThat(excelRows(path + range, adminOf(HOME))).as(path).isEqualTo(HOME_ROWS + 1);
            assertThat(excelRows(path + range, adminOf(OTHER))).as(path).isEqualTo(OTHER_ROWS + 1);
        }
    }

    private int excelRows(String path, String token) throws Exception {
        HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        java.nio.file.Path file = java.nio.file.Files.createTempFile("export", ".xlsx");
        try {
            java.nio.file.Files.write(file, response.body());
            try (var zip = new java.util.zip.ZipFile(file.toFile());
                 var sheet = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml"))) {
                return new String(sheet.readAllBytes(), StandardCharsets.UTF_8).split("<row ").length - 1;
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    @Test
    @DisplayName("한 병원에서 저장된 자격 조회 캐시는 다른 병원에 나가지 않는다")
    void qualificationCacheIsSeparated() throws Exception {
        // given
        HttpResponse<String> own = get("/api/qualification/patient/" + homePatientA, token(homeStaff, "STAFF", HOME));

        // when
        HttpResponse<String> foreign = get("/api/qualification/patient/" + homePatientA, token(otherStaff, "STAFF", OTHER));

        // then
        assertThat(own.statusCode()).isEqualTo(200);
        assertThat(foreign.statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("직원 목록과 상세는 고른 병원 직원만 나오고 다른 병원 직원은 바꿀 수 없다")
    void staffDirectoryFollowsSelectedInstitution() throws Exception {
        // given
        // when
        String home = get("/api/users?page=0&size=50", adminOf(HOME)).body();
        HttpResponse<String> foreign = get("/api/users/" + homeStaff, adminOf(OTHER));
        HttpResponse<String> suspend = post("/api/users/" + homeStaff + "/deactivate", adminOf(OTHER), "");
        HttpResponse<String> unselected = get("/api/users?page=0&size=50", adminOf(null));

        // then
        assertThat(home).contains("repro-home-staff").doesNotContain("repro-other-staff");
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(suspend.statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, homeStaff)).isEqualTo("ACTIVE");
        assertThat(unselected.statusCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("직원 관리 권한은 부여받은 병원에서만 쓰이고 역할 변경과 삭제는 관리자만 한다")
    void staffManagementPermissionIsScoped() throws Exception {
        // given
        String manager = token(homeStaff, "STAFF", HOME);
        int before = get("/api/users?page=0&size=50", manager).statusCode();
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");

        // when
        HttpResponse<String> list = get("/api/users?page=0&size=50", manager);
        HttpResponse<String> own = post("/api/users/" + homeDoctor + "/deactivate", manager, "");
        HttpResponse<String> foreign = post("/api/users/" + otherDoctor + "/deactivate", manager, "");
        HttpResponse<String> adminAccount = post("/api/users/" + admin + "/deactivate", manager, "");
        HttpResponse<String> reset = post("/api/users/" + homeDoctor + "/reset-password", manager, "{\"newPassword\":\"Abcd1234!@\"}");

        // then
        assertThat(before).isEqualTo(403);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).doesNotContain("repro-other-staff").doesNotContain("repro-admin");
        assertThat(own.statusCode()).isEqualTo(200);
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(adminAccount.statusCode()).isEqualTo(404);
        assertThat(reset.statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'User' AND action_type = 'DEACTIVATE'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("권한 관리자는 자기가 가진 권한만 줄 수 있고 권한 관리자는 시스템 관리자만 지정한다")
    void delegationNeverEscalates() throws Exception {
        // given
        String manager = token(homeStaff, "STAFF", HOME);
        String body = "{\"userId\":%d,\"permission\":\"%s\",\"reason\":\"업무 분담\"}";
        HttpResponse<String> appointed = post("/api/finance-permissions", adminOf(HOME), body.formatted(homeStaff, "PERMISSION_MANAGE"));

        // when
        HttpResponse<String> notHeld = post("/api/finance-permissions", manager, body.formatted(homeDoctor, "STAFF_MANAGE"));
        HttpResponse<String> newManager = post("/api/finance-permissions", manager, body.formatted(homeDoctor, "PERMISSION_MANAGE"));
        HttpResponse<String> self = post("/api/finance-permissions", manager, body.formatted(homeStaff, "FEE_REFUND"));
        HttpResponse<String> foreign = post("/api/finance-permissions", adminOf(HOME), body.formatted(otherStaff, "FEE_REFUND"));

        // then
        assertThat(appointed.statusCode()).isEqualTo(201);
        assertThat(notHeld.statusCode()).isEqualTo(403);
        assertThat(newManager.statusCode()).isEqualTo(403);
        assertThat(self.statusCode()).isEqualTo(403);
        assertThat(foreign.statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("운영 현황은 관리자에게 병원별로 모두 보이고 담당자에게는 부여받은 병원만 보인다")
    void operationStatusScope() throws Exception {
        // given
        seedWork();
        String staff = token(homeStaff, "STAFF", HOME);
        int before = get("/api/operations/status", staff).statusCode();
        grantPermission(homeStaff, HOME, "OPERATION_STATUS_VIEW");

        // when
        JsonNode all = json.readTree(get("/api/operations/status", adminOf(null)).body()).path("institutions");
        JsonNode own = json.readTree(get("/api/operations/status", staff).body()).path("institutions");
        JsonNode items = json.readTree(get("/api/admin/ai/review-items", adminOf(OTHER)).body());
        HttpResponse<String> unselected = get("/api/admin/ai/review-items", adminOf(null));
        Long homeItem = jdbc.queryForObject("SELECT MIN(item_id) FROM ai_review_item", Long.class);
        HttpResponse<String> foreignDecision = post("/api/admin/ai/review-items/" + homeItem + "/decision", adminOf(OTHER),
                "{\"approve\":true,\"note\":\"확인\"}");

        // then
        assertThat(before).isEqualTo(403);
        assertThat(all).hasSize(2);
        assertThat(all.get(0).path("reviewItems").path("PENDING").asInt()).isEqualTo(HOME_ROWS);
        assertThat(all.get(1).path("reviewItems").path("PENDING").asInt()).isEqualTo(OTHER_ROWS);
        assertThat(all.get(0).path("paymentRecovery").path("PENDING").asInt()).isEqualTo(HOME_ROWS);
        assertThat(own).hasSize(1);
        assertThat(own.get(0).path("institutionCode").asText()).isEqualTo(HOME);
        assertThat(items).hasSize(OTHER_ROWS);
        assertThat(unselected.statusCode()).isEqualTo(403);
        assertThat(foreignDecision.statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("관리자가 병원을 전환하면 새 토큰으로 그 병원 환자만 보이고 전환이 감사 기록에 남으며 이전 토큰은 못 쓴다")
    void adminSwitchesInstitution() throws Exception {
        // given
        var tokens = jwtUtil.generateTokenPair(admin, "ADMIN", null);
        String access = tokens.getAccessToken().getValue();
        String refresh = tokens.getRefreshToken().getValue();
        refreshTokenService.saveRefreshToken(admin, refresh);
        String body = "{\"institutionCode\":\"%s\",\"refreshToken\":\"%s\"}";

        // when
        HttpResponse<String> unknown = post("/api/institution-selection", access, body.formatted("T999", refresh));
        HttpResponse<String> switched = post("/api/institution-selection", access, body.formatted(OTHER, refresh));
        String selected = json.readTree(switched.body()).path("accessToken").asText();
        HttpResponse<String> list = get("/api/patient?page=0&size=50", selected);
        HttpResponse<String> foreign = get("/api/patient/" + homePatientA, selected);
        HttpResponse<String> oldToken = get("/api/patient?page=0&size=50", access);
        HttpResponse<String> replay = post("/api/institution-selection", selected, body.formatted(HOME, refresh));

        // then
        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(switched.statusCode()).isEqualTo(200);
        assertThat(listedPatientNos(list.body())).containsExactly(otherPatient);
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(oldToken.statusCode()).isEqualTo(401);
        assertThat(replay.statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'SWITCH' AND entity_id = ?",
                Integer.class, OTHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("일반 직원은 병원을 전환할 수 없다")
    void staffCannotSwitchInstitution() throws Exception {
        // given
        String token = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> response = post("/api/institution-selection", token,
                "{\"institutionCode\":\"" + OTHER + "\",\"refreshToken\":\"none\"}");

        // then
        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("병원을 고른 관리자는 그 병원 환자를 등록하고 수정하며 다른 병원 환자는 바꾸거나 지울 수 없다")
    void adminWritesOnlyInSelectedInstitution() throws Exception {
        // given
        Long created = registerWithToken(adminOf(HOME), "합성사", SYNTHETIC_RRN_EXTRA, 7);

        // when
        HttpResponse<String> own = put("/api/patient/" + created, adminOf(HOME), "{\"patientAddress\":\"합성시 새로구\"}");
        HttpResponse<String> foreign = put("/api/patient/" + created, adminOf(OTHER), "{\"patientAddress\":\"합성시 침범구\"}");

        // then
        assertThat(storedInstitution(created)).isEqualTo(HOME);
        assertThat(own.statusCode()).isEqualTo(200);
        assertThat(foreign.statusCode()).isEqualTo(404);
    }

    private Long institution(String code, String name) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO institution (institution_code, institution_name, is_active, intt_cd, created_date, last_modified_date) "
                            + "VALUES (?, ?, true, ?, NOW(6), NOW(6))", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, code);
            statement.setString(2, name);
            statement.setString(3, code);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private Long user(String loginId, String role, String inttCd) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO `user` (role, account_status, login_id, password, name, intt_cd, created_date, last_modified_date) "
                            + "VALUES (?, 'ACTIVE', ?, 'synthetic-not-a-password', ?, ?, NOW(6), NOW(6))", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, role);
            statement.setString(2, loginId);
            statement.setString(3, loginId);
            statement.setString(4, inttCd);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private record Tab(String access, String refresh) {
    }

    private Tab openTab(String institution) {
        var tokens = jwtUtil.generateTokenPair(admin, "ADMIN", institution);
        refreshTokenService.saveRefreshToken(admin, tokens.getRefreshToken().getValue());
        return new Tab(tokens.getAccessToken().getValue(), tokens.getRefreshToken().getValue());
    }

    private HttpResponse<String> switchTo(Tab tab, String institution) throws Exception {
        return post("/api/institution-selection", tab.access(),
                "{\"institutionCode\":\"" + institution + "\",\"refreshToken\":\"" + tab.refresh() + "\"}");
    }

    private HttpResponse<String> refresh(Tab tab) throws Exception {
        return post("/api/auth/refresh", tab.access(), "{\"refreshToken\":\"" + tab.refresh() + "\"}");
    }

    private Tab tabOf(HttpResponse<String> response) throws IOException {
        JsonNode body = json.readTree(response.body());
        return new Tab(body.path("accessToken").asText(), body.path("refreshToken").asText());
    }

    @Test
    @DisplayName("한 탭에서 병원을 바꿔도 다른 탭은 원래 병원 자료만 보고 갱신한 뒤에도 병원이 섞이지 않는다")
    void tabsKeepTheirOwnInstitution() throws Exception {
        // given
        Tab first = openTab(HOME);
        Tab second = openTab(HOME);

        // when
        Tab switched = tabOf(switchTo(first, OTHER));
        HttpResponse<String> secondList = get("/api/patient?page=0&size=50", second.access());
        Tab secondRefreshed = tabOf(refresh(second));
        Tab switchedRefreshed = tabOf(refresh(switched));
        HttpResponse<String> secondAfter = get("/api/patient?page=0&size=50", secondRefreshed.access());
        HttpResponse<String> switchedAfter = get("/api/patient?page=0&size=50", switchedRefreshed.access());

        // then
        assertThat(listedPatientNos(secondList.body())).containsExactlyInAnyOrder(homePatientA, homePatientB);
        assertThat(listedPatientNos(secondAfter.body())).containsExactlyInAnyOrder(homePatientA, homePatientB);
        assertThat(listedPatientNos(switchedAfter.body())).containsExactly(otherPatient);
    }

    @Test
    @DisplayName("전환에 쓴 액세스 토큰과 갱신 토큰은 모두 다시 쓸 수 없다")
    void switchedTokensCannotBeReused() throws Exception {
        // given
        Tab before = openTab(HOME);
        int usable = get("/api/patient?page=0&size=50", before.access()).statusCode();

        // when
        HttpResponse<String> switched = switchTo(before, OTHER);
        HttpResponse<String> oldAccess = get("/api/patient?page=0&size=50", before.access());
        HttpResponse<String> oldRefresh = post("/api/auth/refresh", tabOf(switched).access(),
                "{\"refreshToken\":\"" + before.refresh() + "\"}");

        // then
        assertThat(usable).isEqualTo(200);
        assertThat(switched.statusCode()).isEqualTo(200);
        assertThat(oldAccess.statusCode()).isEqualTo(401);
        assertThat(oldAccess.body()).doesNotContain(HOME_NAME_A);
        assertThat(oldRefresh.statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("같은 갱신 토큰으로 동시에 여덟 번 전환하면 한 번만 성공하고 감사 기록도 한 줄이다")
    void concurrentSwitchSucceedsOnce() throws Exception {
        // given
        Tab tab = openTab(HOME);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<Integer>> results = new ArrayList<>();

        // when
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return switchTo(tab, OTHER).statusCode();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (var result : results) {
            statuses.add(result.get(60, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();

        // then
        assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
        assertThat(statuses).filteredOn(status -> status != 200).hasSize(7).allMatch(status -> status == 401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'SWITCH'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("남의 갱신 토큰으로는 전환할 수 없고 전환 기록도 남지 않는다")
    void switchRejectsRefreshTokenOfAnotherUser() throws Exception {
        // given
        Tab own = openTab(HOME);
        var stolen = jwtUtil.generateTokenPair(homeStaff, "STAFF", HOME);
        refreshTokenService.saveRefreshToken(homeStaff, stolen.getRefreshToken().getValue());

        // when
        HttpResponse<String> response = switchTo(new Tab(own.access(), stolen.getRefreshToken().getValue()), OTHER);

        // then
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'SWITCH'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("업무 권한을 회수하거나 소속을 빼면 이미 받은 토큰으로도 다음 요청부터 막힌다")
    void revocationAppliesToIssuedTokens() throws Exception {
        // given
        String staff = token(homeStaff, "STAFF", HOME);
        grantPermission(homeStaff, HOME, "OPERATION_STATUS_VIEW");
        int granted = get("/api/operations/status", staff).statusCode();
        Long grantId = jdbc.queryForObject("SELECT MAX(grant_id) FROM finance_permission_grant", Long.class);

        // when
        HttpResponse<String> revoked = post("/api/finance-permissions/" + grantId + "/revoke", openTab(HOME).access(),
                "{\"reason\":\"담당 변경\"}");
        int afterRevoke = get("/api/operations/status", staff).statusCode();
        int patientsBefore = get("/api/patient/" + homePatientA, staff).statusCode();
        jdbc.update("DELETE FROM user_institution WHERE user_id = ?", homeStaff);
        HttpResponse<String> patientsAfter = get("/api/patient/" + homePatientA, staff);

        // then
        assertThat(granted).isEqualTo(200);
        assertThat(revoked.statusCode()).isLessThan(300);
        assertThat(afterRevoke).isEqualTo(403);
        assertThat(patientsBefore).isEqualTo(200);
        assertThat(patientsAfter.statusCode()).isEqualTo(403);
        assertThat(patientsAfter.body()).doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("정지된 직원과 정지된 관리자는 이미 받은 토큰으로 조회와 갱신과 전환을 못 한다")
    void suspendedAccountsLoseEverySession() throws Exception {
        // given
        Long secondAdmin = user("repro-second-admin", "ADMIN", null);
        Tab operator = new Tab(jwtUtil.generateTokenPair(secondAdmin, "ADMIN", HOME).getAccessToken().getValue(), "");
        Tab target = openTab(HOME);
        String staff = token(homeStaff, "STAFF", HOME);
        Thread.sleep(1100);

        // when
        int staffStopped = post("/api/users/" + homeStaff + "/deactivate", operator.access(), "").statusCode();
        int adminStopped = post("/api/users/" + admin + "/deactivate", operator.access(), "").statusCode();

        // then
        assertThat(staffStopped).isEqualTo(200);
        assertThat(adminStopped).isEqualTo(200);
        assertThat(get("/api/patient/" + homePatientA, staff).statusCode()).isEqualTo(401);
        assertThat(get("/api/patient?page=0&size=50", target.access()).statusCode()).isEqualTo(401);
        assertThat(refresh(target).statusCode()).isEqualTo(401);
        assertThat(switchTo(target, OTHER).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("고른 병원이 사용 중지되면 관리자의 기존 토큰은 그 병원 자료를 받지 못한다")
    void deactivatedInstitutionClosesSelection() throws Exception {
        // given
        Tab tab = openTab(OTHER);
        int before = get("/api/patient/" + otherPatient, tab.access()).statusCode();
        jdbc.update("UPDATE institution SET is_active = false WHERE institution_code = ?", OTHER);

        // when
        HttpResponse<String> after = get("/api/patient/" + otherPatient, tab.access());
        HttpResponse<String> renewed = get("/api/patient/" + otherPatient, tabOf(refresh(tab)).access());

        // then
        assertThat(before).isEqualTo(200);
        assertThat(after.statusCode()).isEqualTo(403);
        assertThat(renewed.statusCode()).isEqualTo(403);
        assertThat(after.body()).doesNotContain(SYNTHETIC_OTHER_RRN);
    }

    @Test
    @DisplayName("병원을 고른 관리자도 처방과 진료 시작과 동의서와 검사 결과 등록은 할 수 없고 의사는 진료를 시작할 수 있다")
    void adminCannotPerformMedicalActs() throws Exception {
        // given
        seedWork();
        String selected = token(admin, "ADMIN", HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        Long prescription = jdbc.queryForObject("SELECT MAX(prescription_id) FROM prescription WHERE intt_cd = ?", Long.class, HOME);
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        jdbc.update("UPDATE treatments SET treatment_status = 'PENDING', treatment_end_time = NULL WHERE treatment_id = ?", treatment);
        String prescriptionBody = "{\"treatmentId\":" + treatment + ",\"patientNo\":" + homePatientA + ",\"prescriptionDocId\":"
                + homeDoctor + ",\"prescriptionType\":\"OUTPATIENT\",\"prescriptionItems\":[]}";

        // when
        int registered = post("/api/prescription/register", selected, prescriptionBody).statusCode();
        int cancelled = post("/api/prescription/" + prescription + "/cancel", selected, "{\"cancelReason\":\"정리\"}").statusCode();
        int dispensed = post("/api/prescription/" + prescription + "/dispense", selected, "").statusCode();
        int started = post("/api/treatment/" + treatment + "/start", selected, "").statusCode();
        int consent = post("/api/consents", selected, "{\"patientNo\":" + homePatientA + ",\"templateCode\":\"SURGERY\"}").statusCode();
        int prescribed = post("/api/prescription/" + prescription + "/prescribe", selected, "").statusCode();
        int completed = post("/api/treatment/" + treatment + "/complete", selected, "{\"treatmentComment\":\"정리\"}").statusCode();
        int updated = put("/api/treatment/" + treatment, selected, "{}").statusCode();
        int explained = put("/api/consents/1/explanation", selected, "{}").statusCode();
        int signed = post("/api/consents/1/signature", selected, "{}").statusCode();
        int confirmed = post("/api/consents/1/confirm", selected, "").statusCode();
        int doctorStarted = post("/api/treatment/" + treatment + "/start", doctor, "").statusCode();

        // then
        assertThat(List.of(registered, cancelled, dispensed, started, consent)).containsOnly(403);
        for (String kind : List.of("blood-bank", "result", "journal")) {
            assertThat(post("/api/examination/" + kind + "/register", selected, "{}").statusCode()).as(kind + " 등록").isEqualTo(403);
            assertThat(put("/api/examination/" + kind + "/1", selected, "{}").statusCode()).as(kind + " 수정").isEqualTo(403);
        }
        assertThat(List.of(prescribed, completed, updated, explained, signed, confirmed)).containsOnly(403);
        assertThat(jdbc.queryForObject("SELECT prescription_status FROM prescription WHERE prescription_id = ?", String.class,
                prescription)).isEqualTo("PENDING");
        assertThat(doctorStarted).isLessThan(300);
    }

    @Test
    @DisplayName("휴가 승인은 권한을 받은 병원의 대기 신청만 되고 자기 신청과 처리된 신청은 거절된다")
    void leaveApprovalIsScopedAndSingleUse() throws Exception {
        // given
        seedWork();
        Long homeLeave = jdbc.queryForObject("SELECT MAX(leave_id) FROM `leave` WHERE intt_cd = ?", Long.class, HOME);
        Long otherLeave = jdbc.queryForObject("SELECT MAX(leave_id) FROM `leave` WHERE intt_cd = ?", Long.class, OTHER);
        Long approver = user("repro-approver", "STAFF", HOME);
        membership(approver, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        String token = token(approver, "STAFF", HOME);
        String owner = token(homeStaff, "STAFF", HOME);

        // when
        int withoutGrant = put("/api/attendance/leave/" + homeLeave + "/approve", token, "").statusCode();
        grantPermission(approver, HOME, "LEAVE_APPROVE");
        grantPermission(homeStaff, HOME, "LEAVE_APPROVE");
        int own = put("/api/attendance/leave/" + homeLeave + "/approve", owner, "").statusCode();
        int foreign = put("/api/attendance/leave/" + otherLeave + "/approve", token, "").statusCode();
        int approved = put("/api/attendance/leave/" + homeLeave + "/approve", token, "").statusCode();
        int reversed = put("/api/attendance/leave/" + homeLeave + "/reject", token, "").statusCode();

        // then
        assertThat(withoutGrant).isEqualTo(403);
        assertThat(own).isEqualTo(403);
        assertThat(foreign).isEqualTo(404);
        assertThat(approved).isEqualTo(200);
        assertThat(reversed).isBetween(400, 499);
        assertThat(jdbc.queryForObject("SELECT status FROM `leave` WHERE leave_id = ?", String.class, homeLeave)).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("같은 휴가를 두 담당자가 동시에 승인하고 반려하는 일을 열 번 반복해도 매번 하나만 처리된다")
    void concurrentLeaveDecisionKeepsFirstResult() throws Exception {
        // given
        seedWork();
        Long homeId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        List<String> tokens = new ArrayList<>();
        for (String login : List.of("repro-approver-a", "repro-approver-b")) {
            Long approver = user(login, "STAFF", HOME);
            membership(approver, homeId);
            grantPermission(approver, HOME, "LEAVE_APPROVE");
            tokens.add(token(approver, "STAFF", HOME));
        }
        Long leave = jdbc.queryForObject("SELECT MAX(leave_id) FROM `leave` WHERE intt_cd = ?", Long.class, HOME);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        List<Integer> successes = new ArrayList<>();
        List<String> mismatches = new ArrayList<>();

        // when
        for (int round = 0; round < 10; round++) {
            jdbc.update("UPDATE `leave` SET status = 'PENDING' WHERE leave_id = ?", leave);
            var start = new java.util.concurrent.CountDownLatch(1);
            var approve = pool.submit(() -> {
                start.await();
                return put("/api/attendance/leave/" + leave + "/approve", tokens.get(0), "").statusCode();
            });
            var reject = pool.submit(() -> {
                start.await();
                return put("/api/attendance/leave/" + leave + "/reject", tokens.get(1), "").statusCode();
            });
            start.countDown();
            boolean approved = approve.get(60, java.util.concurrent.TimeUnit.SECONDS) == 200;
            boolean rejected = reject.get(60, java.util.concurrent.TimeUnit.SECONDS) == 200;
            successes.add((approved ? 1 : 0) + (rejected ? 1 : 0));
            String stored = jdbc.queryForObject("SELECT status FROM `leave` WHERE leave_id = ?", String.class, leave);
            if (!stored.equals(approved ? "APPROVED" : "REJECTED")) {
                mismatches.add(round + " " + stored);
            }
        }
        pool.shutdown();

        // then
        assertThat(successes).containsOnly(1);
        assertThat(mismatches).isEmpty();
    }

    @Test
    @DisplayName("직원 관리 담당자는 권한 관리자와 겸직 직원을 정지할 수 없고 퇴직하면 받은 권한이 모두 회수된다")
    void staffManagerCannotRemoveManagersAndRetirementRevokesGrants() throws Exception {
        // given
        Long homeId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long otherId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER);
        Long permissionManager = user("repro-permission-manager", "STAFF", HOME);
        membership(permissionManager, homeId);
        grantPermission(permissionManager, HOME, "PERMISSION_MANAGE");
        Long shared = user("repro-shared", "STAFF", HOME);
        membership(shared, homeId);
        membership(shared, otherId);
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);

        // when
        int managerStopped = post("/api/users/" + permissionManager + "/deactivate", manager, "").statusCode();
        int sharedStopped = post("/api/users/" + shared + "/retire", manager, "").statusCode();
        int doctorStopped = post("/api/users/" + homeDoctor + "/deactivate", manager, "").statusCode();
        int reactivated = post("/api/users/" + homeDoctor + "/activate", manager, "").statusCode();
        int retired = post("/api/users/" + permissionManager + "/retire", token(admin, "ADMIN", HOME), "").statusCode();

        // then
        assertThat(List.of(managerStopped, sharedStopped, reactivated)).containsOnly(403);
        assertThat(doctorStopped).isEqualTo(200);
        assertThat(retired).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant WHERE user_id = ? AND active_marker = 1",
                Integer.class, permissionManager)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'FinancePermissionGrant' "
                + "AND after_data LIKE '%퇴직 처리%'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("관리자는 고른 병원에 소속된 겸직 직원을 관리하고 소속이 없는 병원에서는 찾지 못한다")
    void adminManagesSharedMemberOnlyWhereTheyBelong() throws Exception {
        // given
        Long homeId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long otherId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER);
        Long shared = user("repro-shared-admin", "STAFF", HOME);
        membership(shared, homeId);
        membership(shared, otherId);
        Long homeOnly = user("repro-home-only", "STAFF", HOME);
        membership(homeOnly, homeId);

        // when
        int sharedStopped = post("/api/users/" + shared + "/deactivate", token(admin, "ADMIN", OTHER), "").statusCode();
        int homeOnlyStopped = post("/api/users/" + homeOnly + "/deactivate", token(admin, "ADMIN", OTHER), "").statusCode();

        // then
        assertThat(sharedStopped).isEqualTo(200);
        assertThat(homeOnlyStopped).isEqualTo(404);
    }

    private HttpResponse<String> delete(String path, String token) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token)
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
    }

    private Long grantId(Long userId, String permission) {
        return jdbc.queryForObject("SELECT MAX(grant_id) FROM finance_permission_grant WHERE user_id = ? AND permission = ?",
                Long.class, userId, permission);
    }

    @Test
    @DisplayName("직원 관리 권한은 관리자만 주고 거두며 담당자는 다른 운영 담당자의 권한을 거두거나 계정을 멈출 수 없다")
    void staffManagerCannotTouchOtherOperators() throws Exception {
        // given
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");
        grantPermission(homeStaff, HOME, "FEE_REFUND");
        Long operator = user("repro-operator", "STAFF", HOME);
        Long clerk = user("repro-clerk", "STAFF", HOME);
        Long homeId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        membership(operator, homeId);
        membership(clerk, homeId);
        grantPermission(operator, HOME, "STATISTICS_VIEW");
        grantPermission(operator, HOME, "FEE_REFUND");
        grantPermission(clerk, HOME, "FEE_REFUND");
        String manager = token(homeStaff, "STAFF", HOME);
        String reason = "{\"reason\":\"업무 조정\"}";
        String body = "{\"userId\":%d,\"permission\":\"%s\",\"reason\":\"업무 분담\"}";

        // when
        int granted = post("/api/finance-permissions", manager, body.formatted(clerk, "STAFF_MANAGE")).statusCode();
        int ownStaffManage = post("/api/finance-permissions/" + grantId(homeStaff, "STAFF_MANAGE") + "/revoke", manager, reason).statusCode();
        int operatorStatistics = post("/api/finance-permissions/" + grantId(operator, "STATISTICS_VIEW") + "/revoke", manager, reason).statusCode();
        int operatorFee = post("/api/finance-permissions/" + grantId(operator, "FEE_REFUND") + "/revoke", manager, reason).statusCode();
        int clerkFee = post("/api/finance-permissions/" + grantId(clerk, "FEE_REFUND") + "/revoke", manager, reason).statusCode();
        int operatorStopped = post("/api/users/" + operator + "/deactivate", manager, "").statusCode();
        int operatorRetired = post("/api/users/" + operator + "/retire", manager, "").statusCode();
        int byAdminGrant = post("/api/finance-permissions", adminOf(HOME), body.formatted(clerk, "STAFF_MANAGE")).statusCode();
        int byAdminRevoke = post("/api/finance-permissions/" + grantId(homeStaff, "STAFF_MANAGE") + "/revoke", adminOf(HOME), reason).statusCode();

        // then
        assertThat(List.of(granted, ownStaffManage, operatorStatistics, operatorFee, operatorStopped, operatorRetired)).containsOnly(403);
        assertThat(clerkFee).isLessThan(300);
        assertThat(byAdminGrant).isEqualTo(201);
        assertThat(byAdminRevoke).isLessThan(300);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, operator)).isEqualTo("ACTIVE");
    }

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("병원을 사용 중지하면 그 병원 직원의 로그인과 토큰과 갱신이 막히고 관리자가 다시 사용하면 새로 로그인할 수 있다")
    void suspendedInstitutionBlocksStaffAndKeepsRecords() throws Exception {
        // given
        String password = java.util.UUID.randomUUID().toString();
        jdbc.update("UPDATE `user` SET password = ? WHERE id = ?", passwordEncoder.encode(password), homeStaff);
        String login = "{\"loginId\":\"repro-home-staff\",\"password\":\"" + password + "\"}";
        Long homeId = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        HttpResponse<String> opened = post("/api/auth/login", adminOf(null), login);
        String access = json.readTree(opened.body()).path("accessToken").asText();
        String refreshBody = "{\"refreshToken\":\"" + json.readTree(opened.body()).path("refreshToken").asText() + "\"}";
        int before = get("/api/patient/" + homePatientA, access).statusCode();
        int patients = patientCount(null);

        // when
        int byStaff = post("/api/institutions/" + homeId + "/deactivate", access, "").statusCode();
        int suspended = post("/api/institutions/" + homeId + "/deactivate", adminOf(null), "").statusCode();
        int oldAccess = get("/api/patient/" + homePatientA, access).statusCode();
        int freshAccess = get("/api/patient/" + homePatientA, token(homeStaff, "STAFF", HOME)).statusCode();
        int refreshed = post("/api/auth/refresh", adminOf(null), refreshBody).statusCode();
        int loginBlocked = post("/api/auth/login", adminOf(null), login).statusCode();
        int adminData = get("/api/patient/" + homePatientA, adminOf(HOME)).statusCode();
        int otherStaffWorks = get("/api/patient/" + otherPatient, token(otherStaff, "STAFF", OTHER)).statusCode();
        int auditWhileSuspended = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'InstitutionStatus'", Integer.class);
        int activated = post("/api/institutions/" + homeId + "/activate", adminOf(null), "").statusCode();
        int oldAfterActivation = get("/api/patient/" + homePatientA, access).statusCode();
        Thread.sleep(1100);
        HttpResponse<String> again = post("/api/auth/login", adminOf(null), login);
        int newAccess = get("/api/patient/" + homePatientA, json.readTree(again.body()).path("accessToken").asText()).statusCode();

        // then
        assertThat(List.of(opened.statusCode(), before)).containsOnly(200);
        assertThat(byStaff).isEqualTo(403);
        assertThat(suspended).isEqualTo(200);
        assertThat(List.of(oldAccess, freshAccess, refreshed, loginBlocked)).containsOnly(401);
        assertThat(adminData).isEqualTo(403);
        assertThat(otherStaffWorks).isEqualTo(200);
        assertThat(auditWhileSuspended).isEqualTo(1);
        assertThat(activated).isEqualTo(200);
        assertThat(oldAfterActivation).isEqualTo(401);
        assertThat(List.of(again.statusCode(), newAccess)).containsOnly(200);
        assertThat(patientCount(null)).isEqualTo(patients);
    }

    @Test
    @DisplayName("계약처는 고른 병원 것만 보이고 바뀌며 소속이 없는 계약처는 어느 병원에도 나오지 않는다")
    void contractsAreScopedByInstitution() throws Exception {
        // given
        seedWork();
        String staff = token(homeStaff, "STAFF", HOME);
        String created = "{\"contractCode\":7010,\"contractName\":\"새빛상사\",\"contractRelationship\":\"기업\",\"contractDiscount\":15}";
        String relay = "{\"patientNo\":" + homePatientB + ",\"contractCode\":%d}";

        // when
        String list = get("/api/contract/list?page=0&size=50", staff).body();
        String search = get("/api/contract/search?keyword=" + encode("상사"), staff).body();
        List<Integer> hidden = List.of(get("/api/contract/7002", staff).statusCode(), get("/api/contract/7003", staff).statusCode(),
                post("/api/contract/7002/deactivate", adminOf(HOME), "").statusCode(),
                post("/api/contract/7003/activate", adminOf(HOME), "").statusCode(),
                post("/api/contract/relay", adminOf(HOME), relay.formatted(7002)).statusCode(),
                post("/api/contract/relay", adminOf(HOME), relay.formatted(7003)).statusCode());
        int register = post("/api/contract/create", adminOf(HOME), created).statusCode();
        int unselected = post("/api/contract/create", adminOf(null), created.replace("7010", "7011")).statusCode();

        // then
        assertThat(list).contains("한빛상사").doesNotContain("가온물산").doesNotContain("이전상사");
        assertThat(search).contains("한빛상사").doesNotContain("이전상사");
        assertThat(hidden).containsOnly(404);
        assertThat(register).isLessThan(300);
        assertThat(unselected).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT intt_cd FROM contract WHERE contract_code = 7010", String.class)).isEqualTo(HOME);
        assertThat(jdbc.queryForObject("SELECT contract_status FROM contract WHERE contract_code = 7002", String.class)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM contract WHERE contract_code = 7003 AND intt_cd IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("근태와 쪽지의 기관 통계는 통계 조회 권한이 있어야 보이고 그 권한으로 남의 쪽지는 열 수 없다")
    void institutionStatisticsNeedPermission() throws Exception {
        // given
        seedWork();
        String today = java.time.LocalDate.now().toString();
        String staff = token(homeStaff, "STAFF", HOME);
        List<String> paths = new ArrayList<>();
        for (String base : List.of("/api/attendance/statistics", "/api/messages/statistics")) {
            paths.add(base + "/daily?date=" + today);
            paths.add(base + "/weekly?startDate=" + today + "&endDate=" + today);
            paths.add(base + "/monthly?year=" + today.substring(0, 4) + "&month=" + Integer.parseInt(today.substring(5, 7)));
        }
        Long viewer = user("repro-viewer", "STAFF", HOME);
        membership(viewer, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        grantPermission(viewer, HOME, "STATISTICS_VIEW");
        String viewerToken = token(viewer, "STAFF", HOME);
        Long message = jdbc.queryForObject("SELECT MAX(message_id) FROM message WHERE intt_cd = ?", Long.class, HOME);

        // when
        List<Integer> plain = new ArrayList<>();
        List<Integer> granted = new ArrayList<>();
        List<Integer> selected = new ArrayList<>();
        for (String path : paths) {
            plain.add(get(path, staff).statusCode());
            granted.add(get(path, viewerToken).statusCode());
            selected.add(get(path, adminOf(HOME)).statusCode());
        }
        int own = get("/api/attendance/statistics/user", staff).statusCode();
        int ownMessages = get("/api/messages/statistics/user", staff).statusCode();
        int ownBody = get("/api/messages/" + message, staff).statusCode();
        HttpResponse<String> foreignBody = get("/api/messages/" + message, viewerToken);
        HttpResponse<String> all = get("/api/messages/all", viewerToken);

        // then
        assertThat(plain).containsOnly(403);
        assertThat(granted).containsOnly(200);
        assertThat(selected).containsOnly(200);
        assertThat(List.of(own, ownMessages, ownBody)).containsOnly(200);
        assertThat(foreignBody.statusCode()).isGreaterThanOrEqualTo(400);
        assertThat(foreignBody.body()).doesNotContain("\"확인\"");
        assertThat(all.body()).doesNotContain("\"확인\"");
    }

    @Test
    @DisplayName("근태이력은 본인 것만 보이고 직원 관리 권한을 받은 원무는 자기 병원만 보며 관리자는 병원을 골라야 개별 기록을 본다")
    void attendanceRecordsFollowPermissionAndInstitution() throws Exception {
        // given
        Long homeInstitution = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long manager = user("repro-attendance-manager", "STAFF", HOME);
        membership(manager, homeInstitution);
        grantPermission(manager, HOME, "STAFF_MANAGE");
        grantPermission(homeDoctor, HOME, "STAFF_MANAGE");
        Long nurse = user("repro-attendance-nurse", "NURSE", HOME);
        membership(nurse, homeInstitution);
        String staff = token(homeStaff, "STAFF", HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        String managerToken = token(manager, "STAFF", HOME);
        String today = java.time.LocalDate.now().toString();
        java.util.function.IntFunction<String> ago = minutes -> java.time.LocalDateTime.now().minusMinutes(minutes)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        String leftAt = ago.apply(0);
        String education = "{\"attendanceType\":\"EDUCATION\",\"attendanceTime\":\"" + ago.apply(8) + "\"}";
        String treatment = "{\"attendanceType\":\"TREATMENT\",\"attendanceTime\":\"" + ago.apply(6) + "\"}";
        String checkOut = "{\"attendanceType\":\"CHECK_OUT\",\"attendanceTime\":\"" + leftAt + "\",\"endTime\":\"" + leftAt + "\"}";
        String path = "/api/attendance/records?from=" + java.time.LocalDate.now().minusDays(1) + "&to=" + today;

        // when
        java.time.LocalDateTime started = java.time.LocalDateTime.now().minusMinutes(10);
        checkedIn(homeStaff, HOME, started);
        checkedIn(homeDoctor, HOME, started);
        checkedIn(nurse, HOME, started);
        checkedIn(otherStaff, OTHER, started);
        List<Integer> saved = List.of(
                post("/api/attendance", staff, education).statusCode(),
                post("/api/attendance", doctor, treatment).statusCode(),
                post("/api/attendance", token(nurse, "NURSE", HOME), treatment.replace(ago.apply(6), ago.apply(4))).statusCode(),
                post("/api/attendance", token(otherStaff, "STAFF", OTHER), education).statusCode());
        int staffTreatment = post("/api/attendance", staff, treatment).statusCode();
        JsonNode own = json.readTree(get(path, staff).body());
        int peek = get(path + "&userId=" + homeDoctor, staff).statusCode();
        JsonNode doctorOwn = json.readTree(get(path, doctor).body());
        JsonNode managed = json.readTree(get(path, managerToken).body());
        JsonNode foreign = json.readTree(get(path + "&userId=" + otherStaff, managerToken).body());
        JsonNode onlyTreatment = json.readTree(get(path + "&type=TREATMENT", managerToken).body());
        int unselected = get(path, token(admin, "ADMIN", null)).statusCode();
        JsonNode selected = json.readTree(get(path, adminOf(OTHER)).body());
        HttpResponse<String> overview = get("/api/attendance/institutions/today", token(admin, "ADMIN", null));
        int managerOverview = get("/api/attendance/institutions/today", managerToken).statusCode();
        int wrongPeriod = get("/api/attendance/records?from=" + today + "&to=2020-01-01", staff).statusCode();
        int left = post("/api/attendance", doctor, checkOut).statusCode();

        // then
        assertThat(saved).containsOnly(201);
        assertThat(staffTreatment).isEqualTo(403);
        assertThat(own.path("manager").asBoolean()).isFalse();
        assertThat(own.path("records").findValuesAsText("userId")).containsExactly(homeStaff.toString(), homeStaff.toString());
        assertThat(peek).isEqualTo(403);
        assertThat(doctorOwn.path("records").findValuesAsText("userId")).containsExactly(homeDoctor.toString(), homeDoctor.toString());
        assertThat(managed.path("manager").asBoolean()).isTrue();
        assertThat(managed.path("records").findValuesAsText("userId")).containsExactly(nurse.toString(), homeDoctor.toString(), homeStaff.toString(),
                nurse.toString(), homeDoctor.toString(), homeStaff.toString());
        assertThat(foreign.path("totalCount").asLong()).isZero();
        assertThat(onlyTreatment.path("records").findValuesAsText("userId")).containsExactly(nurse.toString(), homeDoctor.toString());
        assertThat(unselected).isEqualTo(403);
        assertThat(selected.path("records").findValuesAsText("userId")).containsExactly(otherStaff.toString(), otherStaff.toString());
        assertThat(overview.statusCode()).isEqualTo(200);
        assertThat(json.readTree(overview.body()).findValuesAsText("institutionCode")).contains(HOME, OTHER);
        for (JsonNode row : json.readTree(overview.body())) {
            boolean home = HOME.equals(row.path("institutionCode").asText());
            assertThat(row.path("staffCount").asInt()).isEqualTo(home ? 4 : 2);
            assertThat(row.path("education").asInt()).isEqualTo(1);
            assertThat(row.path("working").asInt()).isEqualTo(home ? 2 : 0);
            assertThat(row.path("notStarted").asInt()).isEqualTo(1);
        }
        assertThat(overview.body()).doesNotContain("userName");
        assertThat(managerOverview).isEqualTo(403);
        assertThat(wrongPeriod).isEqualTo(400);
        assertThat(left).isEqualTo(201);
    }

    @Test
    @DisplayName("출근한 뒤에만 다른 근태를 등록하고 교육과 출장과 식사와 자리 비움에서도 퇴근하면 이전 상태가 끝난 시각과 함께 남는다")
    void attendanceTransitionsAreEnforcedAndPreserved() throws Exception {
        // given
        seedWork();
        jdbc.update("DELETE FROM attendance");
        jdbc.update("UPDATE treatments SET treatment_status = 'IN_PROGRESS', treatment_end_time = NULL WHERE treatment_doc = ?", homeDoctor);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        List<Integer> beforeCheckIn = new ArrayList<>();
        List<Integer> checkOuts = new ArrayList<>();
        List<Integer> afterCheckOut = new ArrayList<>();
        List<Integer> wrongEnds = new ArrayList<>();

        // when
        for (String type : List.of("TREATMENT", "EDUCATION", "FIELD_WORK", "MEAL", "AWAY", "CHECK_OUT")) {
            beforeCheckIn.add(post("/api/attendance", doctor, attendance(type, 1, 0)).statusCode());
        }
        int day = 1;
        for (String type : List.of("EDUCATION", "FIELD_WORK", "MEAL", "AWAY", "TREATMENT")) {
            checkedIn(homeDoctor, HOME, dayAt(day, 8));
            checkOuts.add(post("/api/attendance", doctor, attendance(type, day, 9)).statusCode());
            checkOuts.add(post("/api/attendance", doctor, attendance("CHECK_OUT", day, 18)).statusCode());
            afterCheckOut.add(post("/api/attendance", doctor, attendance(type, day, 19)).statusCode());
            wrongEnds.add(jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ? AND attendance_type = ? "
                    + "AND NOT (end_time <=> DATE_ADD(attendance_time, INTERVAL 9 HOUR))", Integer.class, homeDoctor, type));
            day++;
        }
        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ?", Integer.class, homeDoctor);
        Long ended = jdbc.queryForObject("SELECT MAX(attendance_id) FROM attendance WHERE user_id = ? AND attendance_type = 'MEAL'", Long.class, homeDoctor);
        HttpResponse<String> erased = put("/api/attendance/" + ended, doctor, attendance("MEAL", 3, 9));
        HttpResponse<String> future = post("/api/attendance", doctor, attendance("CHECK_IN", 60, 8));
        HttpResponse<String> backdated = post("/api/attendance", doctor, attendance("CHECK_IN", day, 8));
        checkedIn(homeDoctor, HOME, dayAt(day, 8));
        int nextMeal = post("/api/attendance", doctor, attendance("MEAL", day, 9)).statusCode();
        Long open = jdbc.queryForObject("SELECT MAX(attendance_id) FROM attendance WHERE user_id = ?", Long.class, homeDoctor);
        String back = attendance("CHECK_OUT", day, 10).replace("CHECK_OUT", "MEAL");
        int cameBack = put("/api/attendance/" + open, doctor, back).statusCode();
        membership(homeDoctor, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        String elsewhere = token(homeDoctor, "DOCTOR", OTHER);
        int beforeLeaving = post("/api/attendance", elsewhere, checkIn(java.time.LocalDateTime.now(), null)).statusCode();
        int left = post("/api/attendance", doctor, attendance("CHECK_OUT", day, 11)).statusCode();
        int otherHospital = post("/api/attendance", elsewhere, checkIn(java.time.LocalDateTime.now(), null)).statusCode();
        int ongoing = jdbc.queryForObject("SELECT COUNT(*) FROM treatments WHERE treatment_doc = ? AND treatment_status = 'IN_PROGRESS' "
                + "AND treatment_end_time IS NULL", Integer.class, homeDoctor);

        // then
        assertThat(beforeCheckIn).containsOnly(400);
        assertThat(checkOuts).containsOnly(201);
        assertThat(afterCheckOut).containsOnly(400);
        assertThat(wrongEnds).containsOnly(0);
        assertThat(rows).isEqualTo(15);
        assertThat(ongoing).isEqualTo(HOME_ROWS);
        assertThat(erased.statusCode()).isEqualTo(400);
        assertThat(erased.body()).contains("이미 끝난 근태의 종료 시각은 바꿀 수 없습니다.");
        assertThat(future.statusCode()).isEqualTo(400);
        assertThat(backdated.statusCode()).isEqualTo(400);
        assertThat(backdated.body()).contains("출근은 지금 시각으로만 등록할 수 있습니다.");
        assertThat(future.body()).contains("앞으로의 시각으로는 근태를 등록할 수 없습니다.");
        assertThat(List.of(nextMeal, left, otherHospital)).containsOnly(201);
        assertThat(beforeLeaving).isEqualTo(400);
        assertThat(cameBack).isEqualTo(200);
    }

    @Test
    @DisplayName("같은 직원의 출근 요청이 동시에 여덟 번 와도 한 번만 등록된다")
    void concurrentCheckInIsRegisteredOnce() throws Exception {
        // given
        String staff = token(homeStaff, "STAFF", HOME);
        String body = checkIn(java.time.LocalDateTime.now(), null);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<Integer>> calls = new ArrayList<>();

        // when
        for (int call = 0; call < 8; call++) {
            calls.add(pool.submit(() -> {
                start.await();
                return post("/api/attendance", staff, body).statusCode();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (var call : calls) {
            statuses.add(call.get(60, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();

        // then
        assertThat(statuses).containsOnly(201, 400);
        assertThat(statuses.stream().filter(status -> status == 201).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ?", Integer.class, homeStaff)).isEqualTo(1);
    }

    @Test
    @DisplayName("밤 근무 의사는 자정이 지나도 배정 대상이고 근무 종료를 알 수 없으면 확인 필요로 빠지며 기록은 바뀌지 않는다")
    void nightShiftDoctorStaysAssignableUntilPlannedEnd() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDateTime lastNight = java.util.Collections.max(
                List.of(now.toLocalDate().atStartOfDay().minusHours(2), now.minusHours(20)));

        // when
        checkedIn(homeDoctor, HOME, lastNight);
        Long night = jdbc.queryForObject("SELECT attendance_id FROM attendance WHERE user_id = ?", Long.class, homeDoctor);
        int overtime = put("/api/attendance/" + night, doctor, checkIn(lastNight, now.plusHours(2))).statusCode();
        String working = json.readTree(get("/api/attendance/status/me", doctor).body()).path("status").asText();
        List<Long> atNight = doctors.availableDoctorIds(HOME, department);
        List<Long> elsewhere = doctors.availableDoctorIds(OTHER, department);
        List<Long> otherDepartment = doctors.availableDoctorIds(HOME, department + 1);
        int twice = post("/api/attendance", doctor, checkIn(now, null)).statusCode();
        jdbc.update("INSERT INTO recess (intt_cd, user_id, recess_start, recess_end) VALUES (?, ?, ?, ?)",
                HOME, homeDoctor, now.minusHours(1), now.plusHours(1));
        List<Long> inRecess = doctors.availableDoctorIds(HOME, department);
        jdbc.update("DELETE FROM recess WHERE user_id = ?", homeDoctor);
        jdbc.update("UPDATE attendance SET end_time = ? WHERE user_id = ?", now.minusMinutes(1), homeDoctor);
        String overdue = json.readTree(get("/api/attendance/status/me", doctor).body()).path("status").asText();
        List<Long> afterEnd = doctors.availableDoctorIds(HOME, department);
        int meal = post("/api/attendance", doctor, "{\"attendanceType\":\"MEAL\",\"attendanceTime\":\"" + minute(now) + "\"}").statusCode();
        jdbc.update("UPDATE attendance SET end_time = NULL, attendance_time = ? WHERE user_id = ?", now.minusHours(8), homeDoctor);
        List<Long> withinStandard = doctors.availableDoctorIds(HOME, department);
        jdbc.update("UPDATE attendance SET attendance_time = ? WHERE user_id = ?", now.minusHours(9).minusMinutes(1), homeDoctor);
        String unknown = json.readTree(get("/api/attendance/status/me", doctor).body()).path("status").asText();
        List<Long> unknownEnd = doctors.availableDoctorIds(HOME, department);
        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ? AND end_time IS NULL", Integer.class, homeDoctor);
        Long record = jdbc.queryForObject("SELECT attendance_id FROM attendance WHERE user_id = ?", Long.class, homeDoctor);
        int past = put("/api/attendance/" + record, doctor, checkIn(lastNight, now.minusHours(1))).statusCode();
        int tooLong = put("/api/attendance/" + record, doctor, checkIn(lastNight, now.minusHours(9).plusHours(24).plusMinutes(1))).statusCode();
        int extended = put("/api/attendance/" + record, doctor, checkIn(lastNight, now.plusHours(3))).statusCode();
        List<Long> afterExtension = doctors.availableDoctorIds(HOME, department);

        // then
        assertThat(overtime).isEqualTo(200);
        assertThat(working).isEqualTo("WORKING");
        assertThat(atNight).containsExactly(homeDoctor);
        assertThat(elsewhere).doesNotContain(homeDoctor);
        assertThat(List.of(otherDepartment, inRecess, afterEnd, unknownEnd)).containsOnly(List.of());
        assertThat(List.of(twice, meal, past, tooLong)).containsOnly(400);
        assertThat(List.of(overdue, unknown)).containsOnly("NEEDS_CHECK");
        assertThat(rows).isEqualTo(1);
        assertThat(withinStandard).containsExactly(homeDoctor);
        assertThat(extended).isEqualTo(200);
        assertThat(afterExtension).containsExactly(homeDoctor);
        assertThat(jdbc.queryForList("SELECT after_data FROM audit_log WHERE entity_type = 'AttendancePlannedEnd' AND entity_id = ?",
                String.class, String.valueOf(record))).hasSize(2).allMatch(data -> data.contains(HOME) && data.contains("endTime"));
    }

    @Test
    @DisplayName("한 병원의 근무를 끝내야 다른 병원에 출근할 수 있고 두 병원에서 함께 배정되지 않는다")
    void doctorWorksInOneInstitutionAtATime() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        membership(homeDoctor, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        String home = token(homeDoctor, "DOCTOR", HOME);
        String other = token(homeDoctor, "DOCTOR", OTHER);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var together = new java.util.concurrent.CyclicBarrier(2);

        // when
        List<java.util.concurrent.Future<Integer>> requests = new ArrayList<>();
        for (String token : List.of(home, other)) {
            requests.add(pool.submit(() -> {
                together.await(30, java.util.concurrent.TimeUnit.SECONDS);
                return post("/api/attendance", token, checkIn(now, null)).statusCode();
            }));
        }
        List<Integer> simultaneous = new ArrayList<>();
        for (var request : requests) {
            simultaneous.add(request.get(60, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();
        int created = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ?", Integer.class, homeDoctor);
        jdbc.update("DELETE FROM attendance");
        checkedIn(homeDoctor, HOME, now.minusHours(10));
        String before = jdbc.queryForList("SELECT * FROM attendance WHERE user_id = ?", homeDoctor).toString();
        int unfinished = post("/api/attendance", other, checkIn(now, null)).statusCode();
        String untouched = jdbc.queryForList("SELECT * FROM attendance WHERE user_id = ?", homeDoctor).toString();
        int left = post("/api/attendance", home, "{\"attendanceType\":\"CHECK_OUT\",\"attendanceTime\":\"" + minute(now)
                + "\",\"endTime\":\"" + minute(now) + "\"}").statusCode();
        int moved = post("/api/attendance", other, checkIn(now, null)).statusCode();
        int back = post("/api/attendance", home, checkIn(now, null)).statusCode();
        List<Long> atOther = doctors.availableDoctorIds(OTHER, department);
        List<Long> atHome = doctors.availableDoctorIds(HOME, department);
        jdbc.update("DELETE FROM attendance");
        checkedIn(homeDoctor, HOME, now.minusHours(10));
        checkedIn(homeDoctor, OTHER, now.minusHours(1));
        Long old = jdbc.queryForObject("SELECT attendance_id FROM attendance WHERE intt_cd = ?", Long.class, HOME);
        int extendOld = put("/api/attendance/" + old, home, checkIn(now.minusHours(10), now.plusHours(1))).statusCode();
        jdbc.update("UPDATE attendance SET end_time = ?", now.plusHours(1));
        List<List<Long>> doubled = List.of(doctors.availableDoctorIds(HOME, department), doctors.availableDoctorIds(OTHER, department));

        jdbc.update("DELETE FROM attendance");
        var single = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<Integer> late;
        boolean waited;
        try (java.sql.Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT id FROM `user` WHERE id = " + homeDoctor + " FOR UPDATE");
                 var first = connection.prepareStatement("INSERT INTO attendance (user_id, intt_cd, attendance_type, attendance_time, end_time) "
                         + "VALUES (" + homeDoctor + ", '" + HOME + "', 'CHECK_IN', NOW(6), DATE_ADD(NOW(6), INTERVAL 9 HOUR))")) {
                lock.executeQuery();
                late = single.submit(() -> post("/api/attendance", other, checkIn(now, null)).statusCode());
                Thread.sleep(2000);
                waited = !late.isDone();
                first.executeUpdate();
                connection.commit();
            } finally {
                connection.setAutoCommit(true);
            }
        }
        int lateStatus = late.get(60, java.util.concurrent.TimeUnit.SECONDS);
        single.shutdown();

        // then
        assertThat(waited).isTrue();
        assertThat(lateStatus).isEqualTo(400);
        assertThat(simultaneous).containsExactlyInAnyOrder(201, 400);
        assertThat(created).isEqualTo(1);
        assertThat(List.of(unfinished, back, extendOld)).containsOnly(400);
        assertThat(untouched).isEqualTo(before);
        assertThat(List.of(left, moved)).containsOnly(201);
        assertThat(atOther).containsExactly(homeDoctor);
        assertThat(atHome).isEmpty();
        assertThat(doubled).containsOnly(List.of());
    }

    @Test
    @DisplayName("배정할 의사가 없으면 접수한 사람을 담당자로 두지 않고 대기로 남기며 진료과 간호사에게 알린다")
    void checkInWaitsWithoutDoctor() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long home = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long nurse = user("repro-waiting-nurse", "NURSE", HOME);
        membership(nurse, home);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, nurse);
        String path = "/api/check-in/register";
        String body = "{\"patientNo\":%d,\"departmentId\":" + department + "%s}";

        // when
        HttpResponse<String> byStaff = post(path, token(homeStaff, "STAFF", HOME), body.formatted(homePatientA, ""));
        HttpResponse<String> byOffDutyDoctor = post(path, token(homeDoctor, "DOCTOR", HOME), body.formatted(homePatientB, ""));
        Long waiting = json.readTree(byStaff.body()).path("checkInId").asLong();
        int completed = post("/api/check-in/" + waiting + "/complete", token(homeStaff, "STAFF", HOME), "").statusCode();
        int tooEarly = post("/api/check-in/" + waiting + "/reassign", token(nurse, "NURSE", HOME), "{\"doctorId\":" + homeDoctor + "}").statusCode();
        checkedIn(homeDoctor, HOME, java.time.LocalDateTime.now().minusHours(1));
        int assigned = post("/api/check-in/" + waiting + "/reassign", token(nurse, "NURSE", HOME), "{\"doctorId\":" + homeDoctor + "}").statusCode();
        int staffAsDoctor = post(path, token(homeStaff, "STAFF", HOME), body.formatted(homePatientB, ",\"userId\":" + homeStaff)).statusCode();

        // then
        for (HttpResponse<String> response : List.of(byStaff, byOffDutyDoctor)) {
            assertThat(response.statusCode()).isEqualTo(201);
            assertThat(json.readTree(response.body()).path("userId").isNull()).isTrue();
            assertThat(json.readTree(response.body()).path("waitingDoctor").asBoolean()).isTrue();
        }
        assertThat(List.of(completed, tooEarly, staffAsDoctor)).containsOnly(400);
        assertThat(assigned).isBetween(200, 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE recipient_user_id = ? AND title = '담당의 대기'", Integer.class, nurse)).isEqualTo(2);
    }

    @Test
    @DisplayName("퇴근을 빠뜨린 직원이 새로 출근해도 지난 기록은 그대로 남고 퇴근한 의사는 다음 날에도 퇴근 상태다")
    void forgottenCheckOutIsKeptWhenCheckingInAgain() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();

        // when
        checkedIn(homeDoctor, HOME, dayAt(28, 8));
        int meal = post("/api/attendance", doctor, attendance("MEAL", 28, 12)).statusCode();
        int again = post("/api/attendance", doctor, checkIn(now, now.plusYears(1))).statusCode();
        int nineHours = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ? AND attendance_type = 'CHECK_IN' "
                + "AND end_time = DATE_ADD(attendance_time, INTERVAL 9 HOUR)", Integer.class, homeDoctor);
        List<Long> working = doctors.availableDoctorIds(HOME, department);
        int untouched = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ? AND attendance_time < ? "
                        + "AND (attendance_type = 'CHECK_IN' OR end_time IS NULL)",
                Integer.class, homeDoctor, now.minusHours(1));
        int checkOuts = jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE user_id = ? AND attendance_type = 'CHECK_OUT'",
                Integer.class, homeDoctor);
        jdbc.update("DELETE FROM attendance WHERE user_id = ? AND attendance_time >= ?", homeDoctor, now.minusHours(1));
        int left = post("/api/attendance", doctor, attendance("CHECK_OUT", 28, 18)).statusCode();
        String status = json.readTree(get("/api/attendance/status/me", doctor).body()).path("status").asText();

        // then
        assertThat(List.of(meal, again, left)).containsOnly(201);
        assertThat(working).containsExactly(homeDoctor);
        assertThat(nineHours).isEqualTo(2);
        assertThat(untouched).isEqualTo(2);
        assertThat(checkOuts).isZero();
        assertThat(status).isEqualTo("OFF_DUTY");
    }

    @Test
    @DisplayName("퇴근이 처리되는 동안 들어온 종료 예정 변경은 퇴근을 확인하고 거절된다")
    void plannedEndChangeSeesConcurrentCheckOut() throws Exception {
        // given
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusHours(1));
        Long record = jdbc.queryForObject("SELECT attendance_id FROM attendance WHERE user_id = ?", Long.class, homeDoctor);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<Integer> change;
        boolean waiting;

        // when
        try (java.sql.Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT id FROM `user` WHERE id = " + homeDoctor + " FOR UPDATE");
                 var leave = connection.prepareStatement("INSERT INTO attendance (user_id, intt_cd, attendance_type, attendance_time, end_time) "
                         + "VALUES (" + homeDoctor + ", '" + HOME + "', 'CHECK_OUT', NOW(6), NOW(6))")) {
                lock.executeQuery();
                change = pool.submit(() -> put("/api/attendance/" + record, doctor, checkIn(now.minusHours(1), now.plusHours(12))).statusCode());
                Thread.sleep(2000);
                waiting = !change.isDone();
                leave.executeUpdate();
                connection.commit();
            } finally {
                connection.setAutoCommit(true);
            }
        }
        int status = change.get(60, java.util.concurrent.TimeUnit.SECONDS);
        pool.shutdown();

        // then
        assertThat(waiting).isTrue();
        assertThat(status).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attendance WHERE attendance_id = ? "
                + "AND end_time = DATE_ADD(attendance_time, INTERVAL 9 HOUR)", Integer.class, record)).isEqualTo(1);
    }

    @Test
    @DisplayName("업무 사이트는 관리자와 직원 관리 권한을 받은 원무만 자기 병원에 등록하고 고른 권한의 직원만 본다")
    void workSitesBelongToInstitution() throws Exception {
        // given
        clearWorkSites();
        jdbc.update("DELETE FROM audit_log WHERE entity_type = 'WorkSite'");
        Long manager = user("repro-favorite-manager", "STAFF", HOME);
        membership(manager, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        grantPermission(manager, HOME, "STAFF_MANAGE");
        grantPermission(homeDoctor, HOME, "STAFF_MANAGE");
        String managerToken = token(manager, "STAFF", HOME);
        String staff = token(homeStaff, "STAFF", HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        String path = "/api/work-sites";

        // when
        List<Integer> denied = new ArrayList<>(List.of(
                post(path, staff, site("보험 심사", "https://review.example.org/", "STAFF")).statusCode(),
                post(path, doctor, site("보험 심사", "https://review.example.org/", "STAFF")).statusCode(),
                post(path, token(admin, "ADMIN", null), site("보험 심사", "https://review.example.org/", "STAFF")).statusCode(),
                get(path, token(admin, "ADMIN", null)).statusCode()));
        List<Integer> allowed = new ArrayList<>(List.of(
                post(path, managerToken, site("보험 심사", "https://review.example.org/", "STAFF")).statusCode(),
                post(path, adminOf(HOME), site("약 정보", "http://drug.example.org:8080/a?b=1", "DOCTOR", "NURSE")).statusCode(),
                post(path, adminOf(OTHER), site("다른 병원 사이트", "https://review.example.org/", "STAFF")).statusCode()));
        Long review = siteId(HOME, "보험 심사");
        Long drug = siteId(HOME, "약 정보");
        Long others = siteId(OTHER, "다른 병원 사이트");
        String forStaff = get(path, staff).body();
        String forDoctor = get(path, doctor).body();
        String forManager = get(path, managerToken).body();
        String forOther = get(path, token(otherStaff, "STAFF", OTHER)).body();
        denied.add(put(path + "/" + review, staff, site("바꿈", "https://a.example.org", "STAFF")).statusCode());
        denied.add(delete(path + "/" + review, staff).statusCode());
        List<Integer> hidden = List.of(
                put(path + "/" + others, managerToken, site("바꿈", "https://a.example.org", "STAFF")).statusCode(),
                delete(path + "/" + others, managerToken).statusCode());
        int duplicated = post(path, managerToken, site("같은 주소", "https://review.example.org/", "NURSE")).statusCode();
        allowed.add(put(path + "/" + drug, managerToken, site("약 정보", "http://drug.example.org:8080/a?b=1", "NURSE", "STAFF")).statusCode());
        allowed.add(put(path + "/" + drug, managerToken, site("약 정보", "http://drug.example.org:8080/a?b=1", "NURSE", "STAFF")).statusCode());
        String doctorAfterChange = get(path, doctor).body();
        allowed.add(delete(path + "/" + review, managerToken).statusCode());
        String staffAfterDelete = get(path, staff).body();

        // then
        assertThat(denied).hasSize(6).containsOnly(403);
        assertThat(allowed).containsOnly(200);
        assertThat(hidden).containsOnly(404);
        assertThat(duplicated).isEqualTo(409);
        assertThat(forStaff).isEqualTo("[" + shown(review, "보험 심사", "https://review.example.org/", "STAFF") + "]");
        assertThat(forDoctor).isEqualTo("[" + shown(drug, "약 정보", "http://drug.example.org:8080/a?b=1", "DOCTOR") + "]");
        assertThat(forManager).contains("보험 심사").contains("\"roles\":[\"DOCTOR\",\"NURSE\"]").doesNotContain("다른 병원");
        assertThat(forOther).isEqualTo("[" + shown(others, "다른 병원 사이트", "https://review.example.org/", "STAFF") + "]");
        assertThat(doctorAfterChange).isEqualTo("[]");
        assertThat(staffAfterDelete).isEqualTo("[" + shown(drug, "약 정보", "http://drug.example.org:8080/a?b=1", "STAFF") + "]");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_site WHERE site_id = ? AND site_name = '다른 병원 사이트'", Integer.class, others)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT action_type FROM audit_log WHERE entity_type = 'WorkSite' ORDER BY id", String.class))
                .containsExactly("CREATE", "CREATE", "CREATE", "UPDATE", "DELETE");
        assertThat(jdbc.queryForObject("SELECT after_data FROM audit_log WHERE entity_type = 'WorkSite' AND entity_id = ?", String.class, others.toString()))
                .contains(OTHER).contains("STAFF").contains("review.example.org").contains("다른 병원 사이트");
    }

    @Test
    @DisplayName("업무 사이트의 이름만 바꿔도 감사 기록에 앞뒤 이름이 남고 모양만 다른 같은 주소는 다시 등록되지 않는다")
    void workSiteAuditKeepsNamesAndAddressIsNormalized() throws Exception {
        // given
        clearWorkSites();
        jdbc.update("DELETE FROM audit_log WHERE entity_type = 'WorkSite'");
        String token = adminOf(HOME);
        String path = "/api/work-sites";
        assertThat(post(path, token, site("보험 심사", "HTTPS://A.Example.org:443", "STAFF")).statusCode()).isEqualTo(200);
        Long id = siteId(HOME, "보험 심사");

        // when
        List<Integer> same = List.of(
                post(path, token, site("다른 이름", "https://a.example.org/", "NURSE")).statusCode(),
                post(path, token, site("다른 이름", "https://A.EXAMPLE.ORG", "NURSE")).statusCode());
        int renamed = put(path + "/" + id, token, site("심사 조회", "https://a.example.org/", "STAFF")).statusCode();
        int differentPath = post(path, token, site("경로가 다름", "https://a.example.org/A?q=%2F#b", "NURSE")).statusCode();

        // then
        assertThat(same).containsOnly(409);
        assertThat(List.of(renamed, differentPath)).containsOnly(200);
        assertThat(jdbc.queryForList("SELECT site_url FROM work_site ORDER BY site_id", String.class))
                .containsExactly("https://a.example.org/", "https://a.example.org/A?q=%2F#b");
        Map<String, Object> audit = jdbc.queryForMap("SELECT before_data, after_data FROM audit_log WHERE entity_type = 'WorkSite' AND action_type = 'UPDATE'");
        assertThat(audit.get("before_data").toString()).contains("보험 심사");
        assertThat(audit.get("after_data").toString()).contains("심사 조회");
    }

    @Test
    @DisplayName("업무 사이트를 고칠 때도 가득 찬 권한과 이미 쓰는 주소는 막고 그 안의 사이트는 그대로 고칠 수 있다")
    void workSiteUpdateKeepsLimitAndUniqueAddress() throws Exception {
        // given
        clearWorkSites();
        String token = adminOf(HOME);
        String path = "/api/work-sites";
        for (int index = 0; index < 10; index++) {
            assertThat(post(path, token, site("사이트 " + index, "https://a.example.org/" + index, "STAFF")).statusCode()).isEqualTo(200);
        }
        assertThat(post(path, token, site("간호 자료", "https://n.example.org/", "NURSE")).statusCode()).isEqualTo(200);
        Long nurse = siteId(HOME, "간호 자료");
        Long first = siteId(HOME, "사이트 0");

        // when
        int full = put(path + "/" + nurse, token, site("간호 자료", "https://n.example.org/", "NURSE", "STAFF")).statusCode();
        int taken = put(path + "/" + nurse, token, site("간호 자료", "https://a.example.org/0", "NURSE")).statusCode();
        int inside = put(path + "/" + first, token, site("이름 변경", "https://a.example.org/0", "STAFF")).statusCode();

        // then
        assertThat(List.of(full, taken, inside)).containsExactly(400, 409, 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_site_role WHERE site_id = ? AND role_type = 'STAFF'", Integer.class, nurse)).isZero();
    }

    @Test
    @DisplayName("업무 사이트는 http 와 https 주소만 받고 위험한 주소와 빈 값과 승인 대기 권한은 저장하지 않는다")
    void workSiteRejectsUnsafeAddresses() throws Exception {
        // given
        clearWorkSites();
        String token = adminOf(HOME);
        List<String> addresses = List.of("javascript:alert(1)", " JavaScript:alert(1)", "data:text/html,x", "file:///c:/a", "ftp://a.example.org",
                "//a.example.org", "a.example.org", "https://", "https:a.example.org", "https://id:pw@a.example.org", "https://a.example.org@b.example.org",
                "https://a.example.org:99999", "https://a.example.org\\\\@b.example.org", "https://a.example.org/a b", "https://a.example.org/\\u202e",
                "java\\nscript:alert(1)", "https://a.example.org/" + "a".repeat(500), "");

        // when
        List<String> accepted = new ArrayList<>();
        for (String address : addresses) {
            if (post("/api/work-sites", token, site("사이트", address, "STAFF")).statusCode() != 400) {
                accepted.add(address);
            }
        }
        List<Integer> others = List.of(
                post("/api/work-sites", token, site("", "https://a.example.org", "STAFF")).statusCode(),
                post("/api/work-sites", token, site("가".repeat(51), "https://a.example.org", "STAFF")).statusCode(),
                post("/api/work-sites", token, site("가\\u202e나", "https://a.example.org", "STAFF")).statusCode(),
                post("/api/work-sites", token, site("사이트", "https://a.example.org")).statusCode(),
                post("/api/work-sites", token, site("사이트", "https://a.example.org", "WAIT")).statusCode());

        // then
        assertThat(accepted).isEmpty();
        assertThat(others).containsOnly(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_site", Integer.class)).isZero();
    }

    @Test
    @DisplayName("간호사가 없는 진료과의 배정 대기는 권한 받은 원무에게 알리고 아무도 없으면 관리자 화면에 미처리로 남는다")
    void waitingNoticeFallsBackToStaffManagerThenAdmin() throws Exception {
        // given
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM unhandled_notification");
        departmentOf(homeDoctor);
        jdbc.update("INSERT INTO department (department_code, department_name) SELECT 'NONURSE', '간호사없는과' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM department WHERE department_code = 'NONURSE')");
        Long department = jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'NONURSE'", Long.class);
        Long home = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long manager = user("repro-notice-manager", "STAFF", HOME);
        Long suspended = user("repro-notice-suspended", "STAFF", HOME);
        membership(manager, home);
        membership(suspended, home);
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", suspended);
        grantPermission(manager, HOME, "STAFF_MANAGE");
        grantPermission(suspended, HOME, "STAFF_MANAGE");
        grantPermission(otherStaff, OTHER, "STAFF_MANAGE");
        String managerToken = token(manager, "STAFF", HOME);
        String staff = token(homeStaff, "STAFF", HOME);
        String body = "{\"patientNo\":%d,\"departmentId\":" + department + "}";
        String unhandled = "/api/admin/unhandled-notifications";

        // when
        HttpResponse<String> first = post("/api/check-in/register", staff, body.formatted(homePatientA));
        Long checkIn = json.readTree(first.body()).path("checkInId").asLong();
        List<java.util.Map<String, Object>> notices = jdbc.queryForList("SELECT recipient_user_id, title, body, ref_type, ref_id FROM notification");
        String request = "/api/check-in/" + checkIn + "/assignment-request";
        int byOrdinaryStaff = post(request, staff, "").statusCode();
        int byOtherInstitution = post(request, token(otherStaff, "STAFF", OTHER), "").statusCode();
        int requested = post(request, managerToken, "").statusCode();
        int again = post(request, managerToken, "").statusCode();
        checkedIn(homeDoctor, HOME, java.time.LocalDateTime.now().minusHours(1));
        int reassignByManager = post("/api/check-in/" + checkIn + "/reassign", managerToken, "{\"doctorId\":" + homeDoctor + "}").statusCode();
        jdbc.update("DELETE FROM attendance");
        jdbc.update("UPDATE finance_permission_grant SET active_marker = NULL WHERE user_id = ?", manager);
        HttpResponse<String> second = post("/api/check-in/register", staff, body.formatted(homePatientB));
        Long unattended = json.readTree(second.body()).path("checkInId").asLong();
        int noticesAfterRevoke = jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class);
        var everywhere = json.readTree(get(unhandled, token(admin, "ADMIN", null)).body());
        var otherHospital = json.readTree(get(unhandled, adminOf(OTHER)).body());
        int byStaff = get(unhandled, managerToken).statusCode();
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, homeDoctor);
        checkedIn(homeDoctor, HOME, java.time.LocalDateTime.now().minusHours(1));
        int assignedByAdmin = post("/api/check-in/" + checkIn + "/reassign", adminOf(HOME),
                "{\"doctorId\":" + homeDoctor + ",\"reason\":\"간호사 없음\"}").statusCode();
        var left = json.readTree(get(unhandled, adminOf(HOME)).body());
        Long leftId = left.path(0).path("id").asLong();
        int fromOtherHospital = post(unhandled + "/" + leftId + "/resolve", adminOf(OTHER), "").statusCode();
        int resolved = post(unhandled + "/" + leftId + "/resolve", adminOf(HOME), "").statusCode();
        int resolvedTwice = post(unhandled + "/" + leftId + "/resolve", adminOf(HOME), "").statusCode();

        jdbc.update("UPDATE finance_permission_grant SET active_marker = 1 WHERE user_id = ?", manager);
        String askAgain = "/api/check-in/" + unattended + "/assignment-request";
        List<Integer> reopened = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            post(askAgain, managerToken, "");
            var open = json.readTree(get(unhandled, adminOf(HOME)).body());
            reopened.add(open.size());
            post(unhandled + "/" + open.path(0).path("id").asLong() + "/resolve", adminOf(HOME), "");
        }

        // then
        assertThat(reopened).containsExactly(1, 1);
        assertThat(List.of(first.statusCode(), second.statusCode())).containsOnly(201);
        assertThat(notices).hasSize(1);
        assertThat(((Number) notices.get(0).get("recipient_user_id")).longValue()).isEqualTo(manager);
        assertThat(notices.get(0)).containsEntry("ref_type", "CHECKIN").containsEntry("ref_id", String.valueOf(checkIn));
        assertThat(notices.toString()).doesNotContain(HOME_NAME_A);
        assertThat(List.of(byOrdinaryStaff, reassignByManager, byStaff)).containsOnly(403);
        assertThat(List.of(byOtherInstitution, fromOtherHospital, resolvedTwice)).containsOnly(404);
        assertThat(List.of(requested, again, resolved)).containsOnly(204);
        assertThat(noticesAfterRevoke).isEqualTo(1);
        assertThat(everywhere).hasSize(2);
        assertThat(everywhere.toString()).contains("배정 요청", "담당의 대기", "받을 직원 없음").doesNotContain(HOME_NAME_A, HOME_NAME_B);
        assertThat(otherHospital).isEmpty();
        assertThat(assignedByAdmin).isBetween(200, 204);
        assertThat(left).hasSize(1);
        assertThat(left.path(0).path("refId").asText()).isEqualTo(String.valueOf(unattended));
    }

    @Test
    @DisplayName("배정 요청을 동시에 보내도 한 건만 남고 간호사에게 전달되면 미처리에서 빠진다")
    void concurrentAssignmentRequestsLeaveOneNotice() throws Exception {
        // given
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM unhandled_notification");
        departmentOf(homeDoctor);
        jdbc.update("INSERT INTO department (department_code, department_name) VALUES ('REQNURSE', '요청확인과')");
        Long department = jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'REQNURSE'", Long.class);
        Long home = jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME);
        Long manager = user("repro-request-manager", "STAFF", HOME);
        membership(manager, home);
        grantPermission(manager, HOME, "STAFF_MANAGE");
        String managerToken = token(manager, "STAFF", HOME);
        HttpResponse<String> registered = post("/api/check-in/register", token(homeStaff, "STAFF", HOME),
                "{\"patientNo\":" + homePatientA + ",\"departmentId\":" + department + "}");
        Long checkIn = json.readTree(registered.body()).path("checkInId").asLong();
        String request = "/api/check-in/" + checkIn + "/assignment-request";
        String open = "SELECT COUNT(*) FROM unhandled_notification WHERE title = '배정 요청' AND resolved_at IS NULL";

        // when
        List<Integer> withoutNurse = postTogether(request, managerToken);
        int openWithoutNurse = jdbc.queryForObject(open, Integer.class);
        Long nurse = user("repro-request-nurse", "NURSE", HOME);
        membership(nurse, home);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, nurse);
        List<Integer> withNurse = postTogether(request, managerToken);
        int openWithNurse = jdbc.queryForObject(open, Integer.class);
        jdbc.update("UPDATE check_in SET department_id = NULL WHERE check_in_id = ?", checkIn);
        int withoutDepartment = post(request, managerToken, "").statusCode();

        // then
        assertThat(registered.statusCode()).isEqualTo(201);
        assertThat(withoutNurse).containsOnly(204);
        assertThat(openWithoutNurse).isEqualTo(1);
        assertThat(withNurse).containsOnly(204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE title = '배정 요청' AND recipient_user_id = ?",
                Integer.class, nurse)).isEqualTo(1);
        assertThat(openWithNurse).isZero();
        assertThat(withoutDepartment).isEqualTo(400);
    }

    private List<Integer> postTogether(String path, String token) throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        var together = new java.util.concurrent.CyclicBarrier(4);
        try {
            List<java.util.concurrent.Future<Integer>> requests = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                requests.add(pool.submit(() -> {
                    together.await(30, java.util.concurrent.TimeUnit.SECONDS);
                    return post(path, token, "").statusCode();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (var request : requests) {
                statuses.add(request.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdown();
        }
    }

    @Test
    @DisplayName("업무 사이트를 동시에 등록해도 권한마다 10개를 넘지 않고 같은 주소는 하나만 남는다")
    void workSiteLimitHoldsUnderConcurrency() throws Exception {
        // given
        clearWorkSites();
        String token = adminOf(HOME);
        for (int index = 0; index < 9; index++) {
            assertThat(post("/api/work-sites", token, site("사이트 " + index, "https://a.example.org/" + index, "STAFF")).statusCode()).isEqualTo(200);
        }

        // when
        List<Integer> limited = together(4, index -> site("추가 " + index, "https://b.example.org/" + index, "STAFF"), token);
        List<Integer> same = together(4, index -> site("같은 주소 " + index, "https://c.example.org/", "NURSE"), token);

        // then
        assertThat(limited).containsExactlyInAnyOrder(200, 400, 400, 400);
        assertThat(same).containsExactlyInAnyOrder(200, 409, 409, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_site s JOIN work_site_role r ON r.site_id = s.site_id "
                + "WHERE s.intt_cd = ? AND r.role_type = 'STAFF'", Integer.class, HOME)).isEqualTo(10);
    }

    private List<Integer> together(int count, java.util.function.IntFunction<String> body, String token) throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(count);
        var gate = new java.util.concurrent.CyclicBarrier(count);
        try {
            List<java.util.concurrent.Future<Integer>> requests = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                String request = body.apply(index);
                requests.add(pool.submit(() -> {
                    gate.await(30, java.util.concurrent.TimeUnit.SECONDS);
                    return post("/api/work-sites", token, request).statusCode();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (var request : requests) {
                statuses.add(request.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdown();
        }
    }

    private void clearWorkSites() {
        jdbc.update("DELETE FROM work_site_role");
        jdbc.update("DELETE FROM work_site");
    }

    private Long siteId(String institution, String name) {
        return jdbc.queryForObject("SELECT site_id FROM work_site WHERE intt_cd = ? AND site_name = ?", Long.class, institution, name);
    }

    private static String site(String name, String url, String... roles) {
        return "{\"name\":\"" + name + "\",\"url\":\"" + url + "\",\"roles\":["
                + String.join(",", java.util.Arrays.stream(roles).map(role -> "\"" + role + "\"").toList()) + "]}";
    }

    private static String shown(Long id, String name, String url, String role) {
        return "{\"id\":" + id + ",\"name\":\"" + name + "\",\"url\":\"" + url + "\",\"roles\":[\"" + role + "\"]}";
    }

    private void checkedIn(Long userId, String institution, java.time.LocalDateTime time) {
        jdbc.update("INSERT INTO attendance (user_id, intt_cd, attendance_type, attendance_time, end_time) VALUES (?, ?, 'CHECK_IN', ?, ?)",
                userId, institution, time, time.plusHours(9));
    }

    private static java.time.LocalDateTime dayAt(int day, int hour) {
        return java.time.LocalDate.now().minusDays(30).plusDays(day).atTime(hour, 0);
    }

    @Autowired
    private com.sleekydz86.emrclinical.checkin.service.AvailableDoctorSource doctors;

    private Long departmentOf(Long doctor) {
        jdbc.update("DELETE FROM attendance");
        jdbc.update("DELETE FROM recess");
        jdbc.update("UPDATE treatments SET treatment_status = 'COMPLETED' WHERE treatment_doc = ? AND treatment_status = 'IN_PROGRESS'", doctor);
        jdbc.update("INSERT INTO department (department_code, department_name) SELECT 'NIGHT', '야간진료과' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM department WHERE department_code = 'NIGHT')");
        Long department = jdbc.queryForObject("SELECT MAX(id) FROM department", Long.class);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, doctor);
        return department;
    }

    private static String minute(java.time.LocalDateTime time) {
        return time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private static String checkIn(java.time.LocalDateTime time, java.time.LocalDateTime end) {
        return "{\"attendanceType\":\"CHECK_IN\",\"attendanceTime\":\"" + minute(time) + "\""
                + (end == null ? "" : ",\"endTime\":\"" + minute(end) + "\"") + "}";
    }

    private String attendance(String type, int day, int hour) {
        String time = dayAt(day, hour)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        return "{\"attendanceType\":\"" + type + "\",\"attendanceTime\":\"" + time + "\",\"location\":\"보건소\""
                + ("CHECK_OUT".equals(type) ? ",\"endTime\":\"" + time + "\"" : "") + "}";
    }

    @Test
    @DisplayName("검사 결과 삭제는 사유를 받아 취소로 남기고 기록이 있는 검사와 다른 병원 기록은 지울 수 없다")
    void examinationRecordIsCancelledNotDeleted() throws Exception {
        // given
        seedWork();
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES ('혈액', '검체', '2층', 5000, ?, NOW(6), NOW(6))", HOME);
        Long examination = jdbc.queryForObject("SELECT MAX(examination_id) FROM examination", Long.class);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_result, intt_cd, "
                + "created_date, last_modified_date) VALUES (?, ?, ?, '정상', ?, NOW(6), NOW(6))", examination, homePatientA, treatment, HOME);
        Long result = jdbc.queryForObject("SELECT MAX(examination_result_id) FROM examination_result", Long.class);
        String path = "/api/examination/result/" + result;
        String reason = "?reason=" + encode("중복 입력");

        // when
        int noReason = delete(path, adminOf(HOME)).statusCode();
        int foreign = delete(path + reason, adminOf(OTHER)).statusCode();
        int cancelled = delete(path + reason, adminOf(HOME)).statusCode();
        int repeated = delete(path + reason, adminOf(HOME)).statusCode();
        int hidden = get(path, token(homeDoctor, "DOCTOR", HOME)).statusCode();
        int examinationDelete = post("/api/examination/delete/" + examination + reason, adminOf(HOME), "").statusCode();

        // then
        assertThat(noReason).isEqualTo(400);
        assertThat(foreign).isEqualTo(404);
        assertThat(cancelled).isEqualTo(200);
        assertThat(List.of(repeated, hidden)).containsOnly(404);
        assertThat(examinationDelete).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM examination_result WHERE examination_result_id = ? AND cancelled_by = ? "
                + "AND cancel_reason = '중복 입력' AND cancelled_at IS NOT NULL AND examination_result = '정상'", Integer.class, result, admin)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'ExaminationResult' AND action_type = 'DELETE'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("전광판은 자기 병원 의사의 상태와 가린 환자 이름만 보이고 검사 결과가 나온 환자는 결과 대기로 옮기며 결과를 취소하면 되돌린다")
    void doctorBoardShowsStateAndWaitingPatients() throws Exception {
        // given
        seedWork();
        departmentOf(homeDoctor);
        checkedIn(homeDoctor, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        String staff = token(homeStaff, "STAFF", HOME);
        List<Long> treatments = jdbc.queryForList("SELECT treatment_id FROM treatments WHERE intt_cd = ? ORDER BY treatment_id", Long.class, HOME);
        jdbc.update("UPDATE treatments SET treatment_doc = ?, treatment_status = 'PENDING', treatment_end_time = NULL, treatment_date = NOW(6) "
                + "WHERE intt_cd = ?", homeDoctor, HOME);
        JsonNode before = board(staff);
        jdbc.update("UPDATE treatments SET treatment_status = 'IN_PROGRESS' WHERE treatment_id = ?", treatments.get(0));
        JsonNode examining = board(staff);
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES ('혈액', '검체', '2층', 5000, ?, NOW(6), NOW(6))", HOME);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_result, intt_cd, "
                + "created_date, last_modified_date) SELECT MAX(examination_id), ?, ?, '정상', ?, NOW(6), NOW(6) FROM examination",
                homePatientA, treatments.get(0), HOME);

        // when
        JsonNode withResult = board(staff);
        jdbc.update("UPDATE examination_result SET cancelled_at = NOW(6) WHERE treatment_id = ?", treatments.get(0));
        JsonNode cancelled = board(staff);
        String body = get("/api/doctor-board", staff).body();
        String otherBody = get("/api/doctor-board", token(otherStaff, "STAFF", OTHER)).body();
        int pharmacist = get("/api/doctor-board", token(homeStaff, "PHARMACIST", HOME)).statusCode();
        int records = get("/api/doctor-board", token(homeStaff, "MEDICAL_RECORDS", HOME)).statusCode();

        // then
        assertThat(before.path("state").asText()).isEqualTo("대기");
        assertThat(before.path("waiting")).hasSize(treatments.size());
        assertThat(examining.path("state").asText()).isEqualTo("진찰");
        assertThat(examining.path("inTreatmentCount").asInt()).isEqualTo(1);
        assertThat(examining.path("waiting")).hasSize(treatments.size() - 1);
        assertThat(examining.path("resultWaiting")).isEmpty();
        assertThat(withResult.path("state").asText()).isEqualTo("대기");
        assertThat(withResult.path("inTreatmentCount").asInt()).isZero();
        assertThat(withResult.path("resultWaiting")).hasSize(1);
        assertThat(cancelled.path("resultWaiting")).isEmpty();
        assertThat(cancelled.path("inTreatmentCount").asInt()).isEqualTo(1);
        assertThat(body).contains("합*가").doesNotContain(HOME_NAME_A, HOME_NAME_B, OTHER_NAME);
        assertThat(json.readTree(otherBody).findValuesAsText("doctorId")).doesNotContain(homeDoctor.toString());
        assertThat(otherBody).doesNotContain("합*가");
        assertThat(List.of(pharmacist, records)).containsOnly(403);
    }

    @Test
    @DisplayName("전광판의 부서별 접수와 예약을 모두 더하면 병원 전체 건수와 같고 다른 병원 접수는 섞이지 않는다")
    void doctorBoardDepartmentCountsMatchHospitalTotal() throws Exception {
        // given
        seedWork();
        seedVisit(HOME, homePatientB, homeDoctor, homeStaff);
        Long department = departmentOf(homeDoctor);
        for (Object[] row : List.of(new Object[]{homePatientA, homeDoctor, "PENDING", HOME}, new Object[]{homePatientB, null, "CONFIRMED", HOME},
                new Object[]{homePatientB, homeDoctor, "CANCELLED", HOME}, new Object[]{otherPatient, otherDoctor, "PENDING", OTHER})) {
            jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) "
                    + "VALUES (?, ?, TIMESTAMP(CURDATE(), '12:00:00'), ?, ?)", row);
        }
        jdbc.update("UPDATE check_in SET check_in_status = 'PENDING', department_id = ?, user_id = ?, checkin_day = CURDATE(), check_in_date = NOW(6) "
                + "WHERE intt_cd = ? AND patient_no = ?", department, homeStaff, HOME, homePatientA);
        jdbc.update("UPDATE check_in SET department_id = NULL, checkin_day = CURDATE(), check_in_date = NOW(6) WHERE intt_cd = ? AND patient_no = ?",
                HOME, homePatientB);
        jdbc.update("UPDATE check_in SET department_id = ?, checkin_day = CURDATE(), check_in_date = NOW(6) WHERE intt_cd = ?", department, OTHER);
        String departmentName = jdbc.queryForObject("SELECT department_name FROM department WHERE id = ?", String.class, department);
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        JsonNode total = json.readTree(get("/api/check-in/today/summary", staff).body());
        JsonNode departments = json.readTree(get("/api/doctor-board", staff).body()).path("departments");

        // then
        for (String field : List.of("checkIns", "waitingDoctor", "completed", "reservations")) {
            long sum = 0;
            for (JsonNode row : departments) {
                sum += row.path(field).asLong();
            }
            assertThat(sum).as(field).isEqualTo(total.path(field).asLong());
        }
        assertThat(departments.findValuesAsText("departmentName")).containsExactlyInAnyOrder(departmentName, "진료과 없음");
        for (JsonNode row : departments) {
            boolean named = departmentName.equals(row.path("departmentName").asText());
            assertThat(row.path("checkIns").asInt()).isEqualTo(named ? 3 : 1);
            assertThat(row.path("waitingDoctor").asInt()).isEqualTo(named ? 3 : 0);
            assertThat(row.path("completed").asInt()).isEqualTo(named ? 0 : 1);
            assertThat(row.path("reservations").asInt()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("결과 대기만 남은 의사가 식사하면 식사로 보이고 어제 진료는 빠지며 정지된 의사의 대기 환자는 확인으로 남는다")
    void doctorBoardKeepsAttendanceStateAndLeftPatients() throws Exception {
        // given
        seedWork();
        departmentOf(homeDoctor);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(2));
        String staff = token(homeStaff, "STAFF", HOME);
        List<Long> treatments = jdbc.queryForList("SELECT treatment_id FROM treatments WHERE intt_cd = ? ORDER BY treatment_id", Long.class, HOME);
        jdbc.update("UPDATE treatments SET treatment_doc = ?, treatment_status = 'PENDING', treatment_end_time = NULL, "
                + "treatment_date = DATE_SUB(NOW(6), INTERVAL 1 DAY) WHERE intt_cd = ?", homeDoctor, HOME);
        jdbc.update("UPDATE treatments SET treatment_status = 'IN_PROGRESS', treatment_date = NOW(6) WHERE treatment_id = ?", treatments.get(0));
        jdbc.update("UPDATE treatments SET treatment_date = NOW(6), called_at = NOW(6) WHERE treatment_id = ?", treatments.get(1));
        jdbc.update("INSERT INTO attendance (user_id, intt_cd, attendance_type, attendance_time) VALUES (?, ?, 'MEAL', ?)",
                homeDoctor, HOME, now.minusMinutes(1));

        // when
        JsonNode examining = board(staff);
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES ('혈액', '검체', '2층', 5000, ?, NOW(6), NOW(6))", HOME);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_result, intt_cd, "
                + "created_date, last_modified_date) SELECT MAX(examination_id), ?, ?, '정상', ?, NOW(6), NOW(6) FROM examination",
                homePatientA, treatments.get(0), HOME);
        JsonNode eating = board(staff);
        List<Integer> opened = new ArrayList<>();
        for (String reader : List.of(token(homeDoctor, "DOCTOR", HOME), token(homeStaff, "NURSE", HOME), adminOf(HOME))) {
            opened.add(get("/api/doctor-board", reader).statusCode());
        }
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", homeDoctor);
        JsonNode suspended = board(staff);

        // then
        assertThat(examining.path("state").asText()).isEqualTo("진찰");
        assertThat(eating.path("state").asText()).isEqualTo("식사");
        assertThat(eating.path("resultWaiting")).hasSize(1);
        assertThat(eating.path("waiting")).hasSize(1);
        assertThat(eating.path("waiting").get(0).path("called").asBoolean()).isTrue();
        assertThat(opened).containsOnly(200);
        assertThat(suspended.path("state").asText()).isEqualTo("확인");
        assertThat(suspended.path("waiting")).hasSize(1);
    }

    @Test
    @DisplayName("내 일정은 등록하고 고치고 취소할 수 있으며 근태와 근무 상태는 바뀌지 않고 감사 기록에 제목과 메모가 남지 않는다")
    void myScheduleIsRegisteredChangedAndCancelled() throws Exception {
        // given
        jdbc.update("DELETE FROM work_schedule");
        jdbc.update("DELETE FROM attendance");
        checkedIn(homeDoctor, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        String doctor = token(homeDoctor, "DOCTOR", HOME);

        // when
        List<Integer> created = new ArrayList<>();
        for (String type : List.of("PERSONAL", "EDUCATION", "BUSINESS_TRIP")) {
            created.add(post(SCHEDULES, doctor, schedule(type, "치과 " + type, 9, 10)).statusCode());
        }
        Long id = jdbc.queryForObject("SELECT MIN(schedule_id) FROM work_schedule", Long.class);
        int changed = put(SCHEDULES + "/" + id, doctor, schedule("PERSONAL", "안과", 13, 15)).statusCode();
        JsonNode afterChange = schedulesOf(doctor);
        int cancelled = post(SCHEDULES + "/" + id + "/cancel", doctor, "").statusCode();
        int again = post(SCHEDULES + "/" + id + "/cancel", doctor, "").statusCode();
        int changeCancelled = put(SCHEDULES + "/" + id, doctor, schedule("PERSONAL", "내과", 13, 15)).statusCode();
        JsonNode afterCancel = schedulesOf(doctor);

        // then
        assertThat(created).containsOnly(201);
        assertThat(List.of(changed, cancelled)).allMatch(status -> status < 300);
        assertThat(List.of(again, changeCancelled)).containsOnly(400);
        assertThat(afterChange.findValuesAsText("title")).containsExactly("치과 EDUCATION", "치과 BUSINESS_TRIP", "안과");
        assertThat(afterCancel.findValuesAsText("title")).containsExactly("치과 EDUCATION", "치과 BUSINESS_TRIP");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule WHERE schedule_id = ? AND title = '안과' AND cancelled_at IS NOT NULL",
                Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attendance", Integer.class)).isEqualTo(1);
        assertThat(json.readTree(get("/api/attendance/status/me", doctor).body()).path("status").asText()).isEqualTo("WORKING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'WorkSchedule'", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'WorkSchedule' "
                + "AND CONCAT(IFNULL(before_data, ''), IFNULL(after_data, '')) REGEXP '치과|안과|준비물'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("다른 직원과 관리자와 다른 병원에서는 내 일정을 보거나 고치거나 취소할 수 없고 병원을 바꾸면 그 병원 일정만 나온다")
    void myScheduleIsVisibleOnlyToOwnerInTheInstitution() throws Exception {
        // given
        jdbc.update("DELETE FROM work_schedule");
        membership(homeDoctor, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        String here = token(homeDoctor, "DOCTOR", HOME);
        String there = token(homeDoctor, "DOCTOR", OTHER);
        post(SCHEDULES, here, schedule("PERSONAL", "은행 방문", 9, 10));
        post(SCHEDULES, there, schedule("EDUCATION", "감염 교육", 11, 12));
        Long id = jdbc.queryForObject("SELECT schedule_id FROM work_schedule WHERE intt_cd = ?", Long.class, HOME);

        // when
        List<Integer> denied = new ArrayList<>();
        List<Integer> others = new ArrayList<>();
        for (String other : List.of(token(homeStaff, "STAFF", HOME), adminOf(HOME), token(otherDoctor, "DOCTOR", OTHER), there)) {
            denied.add(put(SCHEDULES + "/" + id, other, schedule("PERSONAL", "바꿈", 9, 10)).statusCode());
            denied.add(post(SCHEDULES + "/" + id + "/cancel", other, "").statusCode());
            if (!other.equals(there)) {
                others.add(schedulesOf(other).size());
            }
        }

        // then
        assertThat(denied).hasSize(8).containsOnly(404);
        assertThat(others).containsOnly(0);
        assertThat(schedulesOf(here).findValuesAsText("title")).containsExactly("은행 방문");
        assertThat(schedulesOf(there).findValuesAsText("title")).containsExactly("감염 교육");
        assertThat(get(SCHEDULES + range(), token(homeStaff, "WAIT", HOME)).statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule WHERE schedule_id = ? AND title = '은행 방문' AND cancelled_at IS NULL",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    @DisplayName("내 휴진 조회는 어느 병원에서 신청한 것인지 함께 알려 주어 달력이 지금 병원 것만 고를 수 있다")
    void myLeaveTellsItsInstitution() throws Exception {
        // given
        membership(homeDoctor, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        String day = java.time.LocalDate.now().plusDays(1).toString();
        String body = "{\"leaveType\":\"ANNUAL\",\"startDate\":\"" + day + "\",\"endDate\":\"" + day + "\"}";

        // when
        int here = post("/api/attendance/leave", token(homeDoctor, "DOCTOR", HOME), body).statusCode();
        int there = post("/api/attendance/leave", token(homeDoctor, "DOCTOR", OTHER), body).statusCode();
        JsonNode mine = json.readTree(get("/api/attendance/leave/my", token(homeDoctor, "DOCTOR", OTHER)).body());

        // then
        assertThat(List.of(here, there)).containsOnly(201);
        assertThat(mine.findValuesAsText("institutionCode")).containsExactlyInAnyOrder(HOME, OTHER);
    }

    @Test
    @DisplayName("일정은 끝이 시작보다 뒤여야 하고 제목과 구분이 있어야 하며 달을 걸친 일정은 양쪽 달에 모두 나온다")
    void myScheduleValidatesInput() throws Exception {
        // given
        jdbc.update("DELETE FROM work_schedule");
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        String overMonth = "{\"type\":\"BUSINESS_TRIP\",\"title\":\"학회\",\"startAt\":\"2027-01-30 09:00\",\"endAt\":\"2027-02-02 18:00\"}";

        // when
        List<Integer> refused = List.of(
                post(SCHEDULES, doctor, schedule("PERSONAL", "역순", 10, 9)).statusCode(),
                post(SCHEDULES, doctor, schedule("PERSONAL", "같은 때", 10, 10)).statusCode(),
                post(SCHEDULES, doctor, schedule("PERSONAL", " ", 9, 10)).statusCode(),
                post(SCHEDULES, doctor, schedule("PERSONAL", "가".repeat(101), 9, 10)).statusCode(),
                post(SCHEDULES, doctor, "{\"title\":\"구분 없음\",\"startAt\":\"2027-01-30 09:00\",\"endAt\":\"2027-01-30 10:00\"}").statusCode(),
                post(SCHEDULES, doctor, schedule("LEAVE", "휴진", 9, 10)).statusCode(),
                get(SCHEDULES + "?from=2027-01-01&to=2027-12-31", doctor).statusCode(), get(SCHEDULES + "?from=abc&to=2027-12-31", doctor).statusCode(),
                get(SCHEDULES + "?from=2027-02-01&to=2027-01-01", doctor).statusCode());
        int saved = post(SCHEDULES, doctor, overMonth).statusCode();
        List<Integer> shown = new ArrayList<>();
        for (String month : List.of("?from=2027-01-01&to=2027-01-31", "?from=2027-02-01&to=2027-02-28", "?from=2027-02-03&to=2027-02-28")) {
            shown.add(json.readTree(get(SCHEDULES + month, doctor).body()).size());
        }

        // then
        assertThat(refused).containsOnly(400);
        assertThat(saved).isEqualTo(201);
        assertThat(shown).containsExactly(1, 1, 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class)).isEqualTo(1);
    }

    private static final String SCHEDULES = "/api/my-schedules";

    private static String range() {
        return "?from=" + java.time.LocalDate.now() + "&to=" + java.time.LocalDate.now().plusDays(1);
    }

    private JsonNode schedulesOf(String token) throws Exception {
        HttpResponse<String> response = get(SCHEDULES + range(), token);
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private static String schedule(String type, String title, int from, int to) {
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(1);
        return "{\"type\":\"" + type + "\",\"title\":\"" + title + "\",\"memo\":\"준비물\",\"startAt\":\"" + minute(day.atTime(from, 0))
                + "\",\"endAt\":\"" + minute(day.atTime(to, 0)) + "\"}";
    }

    @Test
    @DisplayName("휴진과 겹치는 시각의 새 예약과 시각 변경은 거절하고 승인 전 휴진과 다른 병원 휴진과 시간 밖의 예약은 받는다")
    void leaveBlocksOnlyOverlappingReservations() throws Exception {
        // given
        String staff = token(homeStaff, "STAFF", HOME);
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        recess(homeDoctor, HOME, day.atTime(14, 0), day.atTime(16, 0));
        Long pending = leave(homeDoctor, HOME, day.plusDays(1), "PENDING");
        leave(homeDoctor, OTHER, day.plusDays(2), "APPROVED");

        // when
        List<Integer> hourly = new ArrayList<>();
        for (String time : List.of("13:59", "14:00", "15:59", "16:00")) {
            hourly.add(reserve(staff, homePatientA, homeDoctor, day + " " + time).statusCode());
        }
        int beforeApproval = reserve(staff, homePatientA, homeDoctor, day.plusDays(1) + " 10:00").statusCode();
        int otherHospital = reserve(staff, homePatientA, homeDoctor, day.plusDays(2) + " 10:00").statusCode();
        int approved = put("/api/attendance/leave/" + pending + "/approve", adminOf(HOME), "").statusCode();
        HttpResponse<String> afterApproval = reserve(staff, homePatientA, homeDoctor, day.plusDays(1) + " 11:00");
        Long moving = reservationAt(day.atTime(13, 59));
        Long kept = reservationAt(day.plusDays(1).atTime(10, 0));
        int movedIntoRecess = move(staff, moving, day + " 15:00");
        int movedOutside = move(staff, moving, day + " 17:00");
        int onlyCause = put("/api/reservation/" + kept, staff, "{\"reservationChangeCause\":\"연락처 확인\"}").statusCode();
        JsonNode listed = json.readTree(get("/api/reservation/date-range?start=" + day + "&end=" + day.plusDays(2), staff).body());

        // then
        assertThat(hourly).containsExactly(201, 400, 400, 201);
        assertThat(List.of(beforeApproval, otherHospital)).containsOnly(201);
        assertThat(approved).isEqualTo(200);
        assertThat(afterApproval.statusCode()).isEqualTo(400);
        assertThat(afterApproval.body()).contains("휴진");
        assertThat(movedIntoRecess).isEqualTo(400);
        assertThat(movedOutside).isEqualTo(200);
        assertThat(onlyCause).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT CONCAT(reservation_status, ':', user_id) FROM reservation WHERE reservation_id = ?",
                String.class, kept)).isEqualTo("PENDING:" + homeDoctor);
        assertThat(listed).hasSize(4);
        for (JsonNode row : listed) {
            assertThat(row.path("doctorOnLeave").asBoolean()).isEqualTo(row.path("reservationId").asLong() == kept);
        }
    }

    @Test
    @DisplayName("휴진 시간을 지우면 다시 예약과 접수와 배정이 되고 거절로 바뀐 휴진은 막지 않는다")
    void removedLeaveNoLongerBlocks() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        Long recess = recess(homeDoctor, HOME, now.minusHours(1), now.plusHours(1));
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        Long rejected = leave(homeDoctor, HOME, day, "APPROVED");

        // when
        int blockedCheckIn = checkIn(staff, homePatientA, homeDoctor, department, null).statusCode();
        List<Long> blockedCandidates = doctors.availableDoctorIds(HOME, department);
        int blockedReservation = reserve(staff, homePatientA, homeDoctor, day + " 10:00").statusCode();
        int deleted = delete("/api/recess/" + recess, staff).statusCode();
        jdbc.update("UPDATE `leave` SET status = 'REJECTED' WHERE leave_id = ?", rejected);
        List<Long> candidates = doctors.availableDoctorIds(HOME, department);
        int checkedIn = checkIn(staff, homePatientA, homeDoctor, department, null).statusCode();
        int reserved = reserve(staff, homePatientA, homeDoctor, day + " 10:00").statusCode();

        // then
        assertThat(List.of(blockedCheckIn, blockedReservation)).containsOnly(400);
        assertThat(blockedCandidates).isEmpty();
        assertThat(deleted).isEqualTo(204);
        assertThat(candidates).containsExactly(homeDoctor);
        assertThat(List.of(checkedIn, reserved)).containsOnly(201);
    }

    @Test
    @DisplayName("휴진한 의사는 접수에서 고를 수 없고 환자 접수는 다른 의사나 배정 대기로 받으며 예약의 의사는 그대로 둔다")
    void leaveBlocksDoctorChoiceButNotCheckIn() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        String staff = token(homeStaff, "STAFF", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        checkedIn(second, HOME, now.minusMinutes(1));
        Long first = todayReservation(homePatientA, homeDoctor, now);
        Long next = todayReservation(homePatientB, homeDoctor, now);
        leave(homeDoctor, HOME, now.toLocalDate(), "APPROVED");

        // when
        List<Long> candidates = doctors.availableDoctorIds(HOME, department);
        String away = get("/api/check-in/doctors-on-leave?reservationId=" + first, token(homeDoctor, "DOCTOR", HOME)).body();
        String awayElsewhere = get("/api/check-in/doctors-on-leave", token(otherStaff, "STAFF", OTHER)).body();
        int pharmacist = get("/api/check-in/doctors-on-leave", token(homeStaff, "PHARMACIST", HOME)).statusCode();
        HttpResponse<String> chosen = checkIn(staff, homePatientA, homeDoctor, department, first);
        int blank = checkIn(staff, homePatientA, null, department, first).statusCode();
        int another = checkIn(staff, homePatientB, second, department, next).statusCode();
        Long waiting = jdbc.queryForObject("SELECT check_in_id FROM check_in WHERE reservation_id = ?", Long.class, first);
        String admin = adminOf(HOME);
        JsonNode offered = json.readTree(get("/api/check-in/" + waiting + "/candidates", admin).body());
        int reassignedToAway = post("/api/check-in/" + waiting + "/reassign", admin, reassign(homeDoctor)).statusCode();
        String waitingDoctor = String.valueOf(assignedDoctor(first));
        int reassigned = post("/api/check-in/" + waiting + "/reassign", admin, reassign(second)).statusCode();

        // then
        assertThat(candidates).containsExactly(second);
        assertThat(away).isEqualTo("[" + homeDoctor + "]");
        assertThat(awayElsewhere).isEqualTo("[]");
        assertThat(pharmacist).isEqualTo(403);
        assertThat(chosen.statusCode()).isEqualTo(400);
        assertThat(chosen.body()).contains("휴진");
        assertThat(List.of(blank, another)).containsOnly(201);
        assertThat(waitingDoctor).isEqualTo("null");
        assertThat(offered.toString()).contains(String.valueOf(second)).doesNotContain("\"" + homeDoctor + "\"");
        assertThat(reassignedToAway).isEqualTo(400);
        assertThat(reassigned).isLessThan(300);
        assertThat(assignedDoctor(first)).isEqualTo(second);
        assertThat(assignedDoctor(next)).isEqualTo(second);
        assertThat(jdbc.queryForList("SELECT DISTINCT user_id FROM reservation", Long.class)).containsExactly(homeDoctor);
    }

    @Test
    @DisplayName("예약 시각이 휴진과 겹치면 아직 휴진 전이라도 그 의사로 접수하거나 다시 배정할 수 없고 다른 환자는 그 의사로 접수한다")
    void reservationTimeDecidesLinkedCheckIn() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDateTime endOfDay = now.toLocalDate().atTime(23, 59, 59);
        org.junit.jupiter.api.Assumptions.assumeTrue(now.plusMinutes(5).isBefore(endOfDay));
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        Long linked = todayReservation(homePatientA, homeDoctor, endOfDay);
        recess(homeDoctor, HOME, endOfDay.minusMinutes(1), endOfDay.plusHours(1));

        // when
        int chosen = checkIn(staff, homePatientA, homeDoctor, department, linked).statusCode();
        int blank = checkIn(staff, homePatientA, null, department, linked).statusCode();
        Long waiting = jdbc.queryForObject("SELECT check_in_id FROM check_in WHERE reservation_id = ?", Long.class, linked);
        int reassigned = post("/api/check-in/" + waiting + "/reassign", adminOf(HOME), reassign(homeDoctor)).statusCode();
        int walkIn = checkIn(staff, homePatientB, homeDoctor, department, null).statusCode();

        // then
        assertThat(List.of(chosen, reassigned)).containsOnly(400);
        assertThat(List.of(blank, walkIn)).containsOnly(201);
        assertThat(assignedDoctor(linked)).isNull();
    }

    @Test
    @DisplayName("휴진 승인이 끝나기 전에 들어온 예약과 접수와 다시 배정은 기다렸다가 승인된 휴진을 보고 거절된다")
    void requestsWaitForLeaveApprovalInProgress() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        String admin = adminOf(HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        jdbc.update("INSERT INTO check_in (patient_no, department_id, check_in_date, check_in_status, intt_cd) VALUES (?, ?, NOW(6), 'PENDING', ?)",
                homePatientB, department, HOME);
        Long waiting = jdbc.queryForObject("SELECT MAX(check_in_id) FROM check_in", Long.class);
        Long pending = leave(homeDoctor, HOME, now.toLocalDate(), "PENDING");
        jdbc.update("UPDATE `leave` SET end_date = ? WHERE leave_id = ?", now.toLocalDate().plusDays(1), pending);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        List<java.util.concurrent.Future<Integer>> calls;
        List<Boolean> finishedEarly = new ArrayList<>();

        // when
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + homeDoctor + " FOR UPDATE").close();
                statement.executeUpdate("UPDATE `leave` SET status = 'APPROVED' WHERE leave_id = " + pending);
                calls = List.of(
                        pool.submit(() -> reserve(staff, homePatientA, homeDoctor, now.toLocalDate().plusDays(1) + " 10:00").statusCode()),
                        pool.submit(() -> checkIn(staff, homePatientA, homeDoctor, department, null).statusCode()),
                        pool.submit(() -> post("/api/check-in/" + waiting + "/reassign", admin, reassign(homeDoctor)).statusCode()));
                Thread.sleep(1500);
                calls.forEach(call -> finishedEarly.add(call.isDone()));
                connection.commit();
            }
        }
        List<Integer> statuses = new ArrayList<>();
        for (var call : calls) {
            statuses.add(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();

        // then
        assertThat(finishedEarly).containsOnly(false);
        assertThat(statuses).containsOnly(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM check_in WHERE user_id IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    @DisplayName("예약이 먼저 저장되는 중이면 휴진 승인은 기다렸다가 끝나고 예약은 그대로 남아 겹침으로 표시된다")
    void approvalWaitsForReservationInProgress() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(2);
        Long pending = leave(homeDoctor, HOME, day, "PENDING");
        String admin = adminOf(HOME);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<Integer> approval;
        boolean finishedEarly;

        // when
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + homeDoctor + " FOR UPDATE").close();
                statement.executeUpdate("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) VALUES ("
                        + homePatientA + ", " + homeDoctor + ", '" + day + " 10:00:00', 'CONFIRMED', '" + HOME + "')");
                approval = pool.submit(() -> put("/api/attendance/leave/" + pending + "/approve", admin, "").statusCode());
                Thread.sleep(1500);
                finishedEarly = approval.isDone();
                connection.commit();
            }
        }
        int approved = approval.get(30, java.util.concurrent.TimeUnit.SECONDS);
        pool.shutdown();
        JsonNode listed = json.readTree(get("/api/reservation/date-range?start=" + day + "&end=" + day, token(homeStaff, "STAFF", HOME)).body());

        // then
        assertThat(finishedEarly).isFalse();
        assertThat(approved).isEqualTo(200);
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).path("reservationStatus").asText()).isEqualTo("CONFIRMED");
        assertThat(listed.get(0).path("doctorOnLeave").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("휴진 승인과 예약과 접수가 한꺼번에 들어와도 서버 오류 없이 끝나고 뒤에 온 예약은 거절된다")
    void leaveAndRequestsTogetherNeverFail() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        String admin = adminOf(HOME);
        java.time.LocalDate today = java.time.LocalDate.now();
        List<Integer> statuses = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Integer> late = new ArrayList<>();

        // when
        for (int round = 0; round < 8; round++) {
            jdbc.update("DELETE FROM check_in");
            jdbc.update("DELETE FROM reservation");
            jdbc.update("DELETE FROM `leave`");
            java.time.LocalDate day = today.plusDays(1);
            Long pending = leave(homeDoctor, HOME, today, "PENDING");
            jdbc.update("UPDATE `leave` SET end_date = ? WHERE leave_id = ?", day, pending);
            String minute = String.format("%02d", round);
            List<java.util.concurrent.Callable<Integer>> work = List.of(
                    () -> put("/api/attendance/leave/" + pending + "/approve", admin, "").statusCode(),
                    () -> reserve(staff, homePatientA, homeDoctor, day + " 09:" + minute).statusCode(),
                    () -> reserve(staff, homePatientB, homeDoctor, day + " 10:" + minute).statusCode(),
                    () -> checkIn(staff, homePatientA, homeDoctor, department, null).statusCode(),
                    () -> checkIn(staff, homePatientB, homeDoctor, department, null).statusCode());
            var pool = java.util.concurrent.Executors.newFixedThreadPool(work.size());
            for (var call : pool.invokeAll(work)) {
                statuses.add(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            pool.shutdown();
            late.add(reserve(staff, homePatientA, homeDoctor, day + " 11:" + minute).statusCode());
        }

        // then
        assertThat(statuses).hasSize(40).isSubsetOf(200, 201, 400);
        assertThat(statuses.stream().filter(status -> status == 200).count()).isEqualTo(8);
        assertThat(late).containsOnly(400);
    }

    @Test
    @DisplayName("휴진한 의사의 예약을 완료 처리해도 접수는 담당의 없이 만들어지고 예약의 의사는 그대로다")
    void leaveKeepsCompletedReservationWaiting() throws Exception {
        // given
        departmentOf(homeDoctor);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        Long present = todayReservation(homePatientB, homeDoctor, now);
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        int beforeLeave = post("/api/reservation/" + present + "/complete", staff, "").statusCode();
        leave(homeDoctor, HOME, now.toLocalDate(), "APPROVED");
        Long away = todayReservation(homePatientA, homeDoctor, now);
        int duringLeave = post("/api/reservation/" + away + "/complete", staff, "").statusCode();

        // then
        assertThat(List.of(beforeLeave, duringLeave)).containsOnly(200);
        assertThat(assignedDoctor(present)).isEqualTo(homeDoctor);
        assertThat(assignedDoctor(away)).isNull();
        assertThat(jdbc.queryForObject("SELECT user_id FROM reservation WHERE reservation_id = ?", Long.class, away)).isEqualTo(homeDoctor);
    }

    @Test
    @DisplayName("담당의를 비운 접수는 예약한 의사의 휴진 승인이 끝나기를 기다렸다가 배정 대기로 남는다")
    void blankCheckInWaitsForReservedDoctorLeave() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(second, HOME, now.minusMinutes(1));
        Long linked = todayReservation(homePatientA, homeDoctor, now);
        Long pending = leave(homeDoctor, HOME, now.toLocalDate(), "PENDING");
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        List<Integer> result = duringLeaveChange("UPDATE `leave` SET status = 'APPROVED' WHERE leave_id = " + pending,
                () -> checkIn(staff, homePatientA, null, department, linked).statusCode());

        // then
        assertThat(result).containsExactly(201);
        assertThat(assignedDoctor(linked)).isNull();
    }

    @Test
    @DisplayName("휴진 시간 등록과 삭제가 진행 중이면 예약은 기다렸다가 끝난 결과대로 거절되거나 저장된다")
    void reservationWaitsForLeaveHoursInProgress() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        String staff = token(homeStaff, "STAFF", HOME);
        java.util.concurrent.Callable<Integer> reserving = () -> reserve(staff, homePatientA, homeDoctor, day + " 14:30").statusCode();

        // when
        List<Integer> whileAdding = duringLeaveChange("INSERT INTO recess (intt_cd, user_id, recess_start, recess_end) VALUES ('"
                + HOME + "', " + homeDoctor + ", '" + day + " 14:00:00', '" + day + " 16:00:00')", reserving);
        List<Integer> whileRemoving = duringLeaveChange("DELETE FROM recess WHERE user_id = " + homeDoctor, reserving);
        List<Integer> together = java.util.Collections.synchronizedList(new ArrayList<>());
        String recess = "{\"userId\":" + homeDoctor + ",\"role\":\"DOCTOR\",\"recessStart\":\"" + day.plusDays(1)
                + " 14:00\",\"recessEnd\":\"" + day.plusDays(1) + " 16:00\"}";
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        for (var call : pool.invokeAll(List.<java.util.concurrent.Callable<Integer>>of(
                () -> post("/api/recess", staff, recess).statusCode(),
                () -> reserve(staff, homePatientB, homeDoctor, day.plusDays(1) + " 15:00").statusCode()))) {
            together.add(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();
        int late = reserve(staff, homePatientB, homeDoctor, day.plusDays(1) + " 15:30").statusCode();

        // then
        assertThat(whileAdding).containsExactly(400);
        assertThat(whileRemoving).containsExactly(201);
        assertThat(together).isSubsetOf(200, 201, 400);
        assertThat(together.get(0)).isLessThan(300);
        assertThat(late).isEqualTo(400);
    }

    @Test
    @DisplayName("담당의를 비운 접수가 두 의사를 확인하는 중에 휴진 시간이 등록돼도 서로 물려 멈추지 않는다")
    void leaveHoursAndBlankCheckInNeverDeadlock() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(second, HOME, now.minusMinutes(1));
        Long linked = todayReservation(homePatientA, homeDoctor, now);
        String staff = token(homeStaff, "STAFF", HOME);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.Future<Integer> call;
        boolean finishedEarly;

        // when
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + second + " FOR UPDATE").close();
                call = pool.submit(() -> checkIn(staff, homePatientA, null, department, linked).statusCode());
                Thread.sleep(1500);
                finishedEarly = call.isDone();
                statement.executeUpdate("INSERT INTO recess (intt_cd, user_id, recess_start, recess_end) VALUES ('" + HOME + "', " + second
                        + ", DATE_SUB(NOW(), INTERVAL 1 HOUR), DATE_ADD(NOW(), INTERVAL 1 HOUR))");
                connection.commit();
            }
        }
        int status = call.get(30, java.util.concurrent.TimeUnit.SECONDS);
        pool.shutdown();

        // then
        assertThat(finishedEarly).isFalse();
        assertThat(status).isEqualTo(201);
        assertThat(assignedDoctor(linked)).isNull();
    }

    @Test
    @DisplayName("예약을 맡은 사람이 의사가 아니면 그 직원이 휴가여도 담당의를 비운 접수는 자동 배정된다")
    void staffLeaveDoesNotStopAutomaticAssignment() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        Long linked = todayReservation(homePatientA, homeStaff, now);
        leave(homeStaff, HOME, now.toLocalDate(), "APPROVED");

        // when
        int status = checkIn(token(homeStaff, "STAFF", HOME), homePatientA, null, department, linked).statusCode();

        // then
        assertThat(status).isEqualTo(201);
        assertThat(assignedDoctor(linked)).isEqualTo(homeDoctor);
    }

    @Test
    @DisplayName("같은 의사의 예약이 저장되는 중이면 휴진 시간 등록과 수정과 삭제는 모두 기다렸다가 끝난다")
    void leaveHoursApiWaitsForSameDoctor() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        String staff = token(homeStaff, "STAFF", HOME);
        Long kept = recess(homeDoctor, HOME, day.atTime(14, 0), day.atTime(15, 0));
        Long removed = recess(homeDoctor, HOME, day.atTime(16, 0), day.atTime(17, 0));
        String unchanged = "SELECT COUNT(*) FROM recess";

        // when
        int added = duringLeaveChange(unchanged, () -> post("/api/recess", staff, recessBody(day, 9, 10)).statusCode()).get(0);
        int changed = duringLeaveChange(unchanged, () -> put("/api/recess/" + kept, staff, recessBody(day, 11, 12)).statusCode()).get(0);
        int deleted = duringLeaveChange(unchanged, () -> delete("/api/recess/" + removed, staff).statusCode()).get(0);

        // then
        assertThat(List.of(added, changed, deleted)).allMatch(status -> status < 300);
        assertThat(jdbc.queryForList("SELECT HOUR(recess_start) FROM recess ORDER BY recess_start", Integer.class)).containsExactly(9, 11);
    }

    private String recessBody(java.time.LocalDate day, int from, int to) {
        return String.format("{\"userId\":%d,\"role\":\"DOCTOR\",\"recessStart\":\"%s %02d:00\",\"recessEnd\":\"%s %02d:00\"}",
                homeDoctor, day, from, day, to);
    }

    private List<Integer> duringLeaveChange(String change, java.util.concurrent.Callable<Integer> request) throws Exception {
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + homeDoctor + " FOR UPDATE").close();
                statement.execute(change);
                var call = pool.submit(request);
                Thread.sleep(1500);
                assertThat(call.isDone()).as("휴진 변경이 끝나기 전에는 기다림").isFalse();
                connection.commit();
                return List.of(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdown();
        }
    }

    private Long leave(Long userId, String institution, java.time.LocalDate day, String status) {
        jdbc.update("INSERT INTO `leave` (user_id, leave_type, start_date, end_date, status, intt_cd) VALUES (?, 'ANNUAL', ?, ?, ?, ?)",
                userId, day, day, status, institution);
        return jdbc.queryForObject("SELECT MAX(leave_id) FROM `leave`", Long.class);
    }

    private Long recess(Long userId, String institution, java.time.LocalDateTime start, java.time.LocalDateTime end) {
        jdbc.update("INSERT INTO recess (intt_cd, user_id, recess_start, recess_end) VALUES (?, ?, ?, ?)", institution, userId, start, end);
        return jdbc.queryForObject("SELECT MAX(id) FROM recess", Long.class);
    }

    private Long secondDoctor(Long department) {
        Long id = user("leave-second-doctor", "DOCTOR", HOME);
        membership(id, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, id);
        return id;
    }

    private Long todayReservation(Long patientNo, Long doctor, java.time.LocalDateTime at) {
        jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) VALUES (?, ?, ?, 'CONFIRMED', ?)",
                patientNo, doctor, at, HOME);
        return jdbc.queryForObject("SELECT MAX(reservation_id) FROM reservation", Long.class);
    }

    private Long reservationAt(java.time.LocalDateTime at) {
        return jdbc.queryForObject("SELECT reservation_id FROM reservation WHERE reservation_datetime = ?", Long.class, at);
    }

    private Long assignedDoctor(Long reservationId) {
        return jdbc.queryForObject("SELECT user_id FROM check_in WHERE reservation_id = ?", Long.class, reservationId);
    }

    private HttpResponse<String> reserve(String token, Long patientNo, Long doctor, String at) throws Exception {
        return post("/api/reservation/register", token,
                "{\"patientNo\":" + patientNo + ",\"userId\":" + doctor + ",\"reservationDate\":\"" + at + "\"}");
    }

    private int move(String token, Long reservationId, String at) throws Exception {
        return put("/api/reservation/" + reservationId, token, "{\"newReservationDate\":\"" + at + "\"}").statusCode();
    }

    private HttpResponse<String> checkIn(String token, Long patientNo, Long doctor, Long department, Long reservationId) throws Exception {
        return post("/api/check-in/register", token, "{\"patientNo\":" + patientNo + ",\"userId\":" + doctor
                + ",\"departmentId\":" + department + ",\"reservationId\":" + reservationId + "}");
    }

    private static String reassign(Long doctor) {
        return "{\"doctorId\":" + doctor + ",\"reason\":\"담당의 휴진\"}";
    }

    private JsonNode board(String token) throws Exception {
        HttpResponse<String> response = get("/api/doctor-board", token);
        assertThat(response.statusCode()).isEqualTo(200);
        for (JsonNode doctor : json.readTree(response.body()).path("doctors")) {
            if (doctor.path("doctorId").asLong() == homeDoctor) {
                return doctor;
            }
        }
        throw new AssertionError("전광판에 의사가 없습니다.");
    }

    @Test
    @DisplayName("관리자의 진료 취소는 사유가 필요하고 완료된 진료는 취소할 수 없으며 감사 기록이 남는다")
    void treatmentCancelNeedsReason() throws Exception {
        // given
        seedWork();
        List<Long> treatments = jdbc.queryForList("SELECT treatment_id FROM treatments WHERE intt_cd = ? ORDER BY treatment_id", Long.class, HOME);
        Long pending = treatments.get(0);
        jdbc.update("UPDATE treatments SET treatment_status = 'PENDING', treatment_end_time = NULL WHERE treatment_id = ?", pending);
        String reason = "?cancelReason=" + encode("환자 요청");

        // when
        int noReason = post("/api/treatment/" + pending + "/cancel", adminOf(HOME), "").statusCode();
        int completed = post("/api/treatment/" + treatments.get(1) + "/cancel" + reason, adminOf(HOME), "").statusCode();
        int foreign = post("/api/treatment/" + pending + "/cancel" + reason, adminOf(OTHER), "").statusCode();
        int cancelled = post("/api/treatment/" + pending + "/cancel" + reason, adminOf(HOME), "").statusCode();

        // then
        assertThat(List.of(noReason, completed)).containsOnly(400);
        assertThat(foreign).isEqualTo(404);
        assertThat(cancelled).isLessThan(300);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'Treatment' AND after_data LIKE '%환자 요청%'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("검사 기록 취소가 먼저 끝나면 기다리던 수정은 거절되고 취소 이력이 지워지지 않는다")
    void waitingUpdateNeverRevivesCancelledRecord() throws Exception {
        // given
        seedWork();
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES ('혈액', '검체', '2층', 5000, ?, NOW(6), NOW(6))", HOME);
        Long examination = jdbc.queryForObject("SELECT MAX(examination_id) FROM examination", Long.class);
        jdbc.update("INSERT INTO equipment (equipment_name, equipment_product_number, equipment_manufacturer, equipment_location, "
                + "equipment_state, intt_cd, created_date, last_modified_date) VALUES ('분석기', 'P-1', '가온', '2층', '정상', ?, NOW(6), NOW(6))", HOME);
        Long equipment = jdbc.queryForObject("SELECT MAX(equipment_id) FROM equipment", Long.class);
        String common = "(examination_id, patient_no, treatment_id, intt_cd, created_date, last_modified_date";
        String values = " VALUES (" + examination + ", " + homePatientA + ", " + treatment + ", 'T001', NOW(6), NOW(6)";
        jdbc.update("INSERT INTO examination_result " + common + ", examination_result)" + values + ", '정상')");
        jdbc.update("INSERT INTO examination_journal " + common + ", user_id, equipment_id)" + values + ", " + homeDoctor + ", " + equipment + ")");
        jdbc.update("INSERT INTO blood_bank " + common + ", user_id, blood_type)" + values + ", " + homeDoctor + ", 'A')");
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        List<String[]> kinds = List.of(new String[]{"result", "examination_result", "examination_result_id"},
                new String[]{"journal", "examination_journal", "examination_journal_id"},
                new String[]{"blood-bank", "blood_bank", "blood_bank_id"});

        // when
        Map<String, Integer> statuses = new ConcurrentHashMap<>();
        Map<String, Integer> kept = new ConcurrentHashMap<>();
        for (String[] kind : kinds) {
            Long id = jdbc.queryForObject("SELECT MAX(" + kind[2] + ") FROM " + kind[1], Long.class);
            try (java.sql.Connection holder = dataSource.getConnection(); Statement work = holder.createStatement()) {
                holder.setAutoCommit(false);
                work.execute("SELECT 1 FROM " + kind[1] + " WHERE " + kind[2] + " = " + id + " FOR UPDATE");
                var update = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return put("/api/examination/" + kind[0] + "/" + id, doctor, "{}").statusCode();
                    } catch (Exception error) {
                        throw new IllegalStateException(error);
                    }
                });
                Thread.sleep(1500);
                assertThat(update.isDone()).as("수정이 기다림 " + kind[0]).isFalse();
                work.execute("UPDATE " + kind[1] + " SET cancelled_at = NOW(6), cancelled_by = " + admin
                        + ", cancel_reason = '중복 입력' WHERE " + kind[2] + " = " + id);
                holder.commit();
                holder.setAutoCommit(true);
                statuses.put(kind[0], update.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            kept.put(kind[0], jdbc.queryForObject("SELECT COUNT(*) FROM " + kind[1] + " WHERE " + kind[2] + " = ? "
                    + "AND cancelled_at IS NOT NULL AND cancel_reason = '중복 입력'", Integer.class, id));
        }

        // then
        assertThat(kept.values()).hasSize(3).containsOnly(1);
        assertThat(statuses.values()).hasSize(3).containsOnly(404);
    }

    @Test
    @DisplayName("소속이 없는 옛 계약처의 해제된 환자 연결은 다시 켤 수 없고 자기 병원 계약처 연결은 켤 수 있다")
    void unassignedContractRelayCannotBeReactivated() throws Exception {
        // given
        seedWork();
        jdbc.update("INSERT INTO contract_relay (patient_no, contract_code, is_active, created_date, last_modified_date) "
                + "VALUES (?, 7003, false, NOW(6), NOW(6))", homePatientA);
        Long unassigned = jdbc.queryForObject("SELECT MAX(contract_relay_id) FROM contract_relay", Long.class);
        Long own = jdbc.queryForObject("SELECT MIN(contract_relay_id) FROM contract_relay WHERE contract_code = 7001", Long.class);
        jdbc.update("UPDATE contract_relay SET is_active = false WHERE contract_relay_id = ?", own);

        // when
        int activated = post("/api/contract/relay/" + unassigned + "/activate", adminOf(HOME), "").statusCode();
        int updated = put("/api/contract/relay/" + unassigned, adminOf(HOME), "{\"isActive\":true}").statusCode();
        int ownActivated = post("/api/contract/relay/" + own + "/activate", adminOf(HOME), "").statusCode();

        // then
        assertThat(List.of(activated, updated)).containsOnly(404);
        assertThat(ownActivated).isLessThan(300);
        assertThat(jdbc.queryForObject("SELECT is_active FROM contract_relay WHERE contract_relay_id = ?", Boolean.class, unassigned)).isFalse();
    }

    private void membership(Long userId, Long institutionId) {
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary, created_date, last_modified_date) "
                + "VALUES (?, ?, true, NOW(6), NOW(6))", userId, institutionId);
    }

    private Long register(Long userId, String inttCd, String name, String rrn, int index) throws Exception {
        return registerWithToken(token(userId, "STAFF", inttCd), name, rrn, index);
    }

    private Long registerWithToken(String token, String name, String rrn, int index) throws Exception {
        HttpResponse<String> response = post("/api/patient/register", token, registerBody(name, rrn, index));
        assertThat(response.statusCode()).as("환경 확인 합성 환자 등록").isEqualTo(201);
        return json.readTree(response.body()).path("patientNo").asLong();
    }

    private String registerBody(String name, String rrn, int index) {
        return "{\"patientName\":\"" + name + "\",\"patientRrn\":\"" + rrn + "\",\"patientGender\":\"F\","
                + "\"patientBirth\":\"1988-02-02\",\"patientEmail\":\"synthetic-repro-" + index + "@example.com\","
                + "\"patientTel\":\"010-0000-000" + index + "\",\"patientForeign\":\"N\"}";
    }

    private int patientCount(String inttCd) {
        if (inttCd == null) {
            return jdbc.queryForObject("SELECT COUNT(*) FROM patient", Integer.class);
        }
        return jdbc.queryForObject("SELECT COUNT(*) FROM patient WHERE intt_cd = ?", Integer.class, inttCd);
    }

    private int nullInstitutionCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM patient WHERE intt_cd IS NULL", Integer.class);
    }

    private String storedAddressCipher(Long patientNo) {
        return jdbc.queryForObject("SELECT patient_address FROM patient WHERE patient_no = ?", String.class, patientNo);
    }

    private String storedInstitution(Long patientNo) {
        return jdbc.queryForObject("SELECT intt_cd FROM patient WHERE patient_no = ?", String.class, patientNo);
    }

    private String token(Long userId, String role, String inttCd) {
        return jwtUtil.generateAccessToken(userId, role, inttCd).getValue();
    }

    private List<Long> listedPatientNos(String body) throws IOException {
        List<Long> numbers = new ArrayList<>();
        JsonNode content = json.readTree(body).path("content");
        content.forEach(node -> numbers.add(node.path("patientNo").asLong()));
        return numbers;
    }

    private List<String> fhirIds(String body) throws IOException {
        List<String> ids = new ArrayList<>();
        json.readTree(body).path("entry").forEach(entry -> ids.add(entry.path("resource").path("id").asText()));
        return ids;
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> put(String path, String token, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String token, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    static final class ExternalQualificationStub {
        private final HttpServer server;
        private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();

        private ExternalQualificationStub(HttpServer server) {
            this.server = server;
        }

        static ExternalQualificationStub start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                ExternalQualificationStub stub = new ExternalQualificationStub(server);
                server.createContext("/", exchange -> {
                    stub.hits.computeIfAbsent(exchange.getRequestURI().getPath(), key -> new AtomicInteger()).incrementAndGet();
                    exchange.getRequestBody().readAllBytes();
                    byte[] reply = "{\"status\":\"SYNTHETIC\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, reply.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(reply);
                    }
                });
                server.start();
                return stub;
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        int hits(String path) {
            AtomicInteger count = hits.get(path);
            return count == null ? 0 : count.get();
        }

        int totalHits() {
            return hits.values().stream().mapToInt(AtomicInteger::get).sum();
        }

        void reset() {
            hits.clear();
        }

        void stop() {
            server.stop(0);
        }
    }
}
