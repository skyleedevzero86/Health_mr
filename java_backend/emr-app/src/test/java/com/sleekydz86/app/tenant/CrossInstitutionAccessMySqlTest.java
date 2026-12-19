package com.sleekydz86.app.tenant;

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
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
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

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("tenant_repro")
            .withUsername("test")
            .withPassword("test");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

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
            return new LettuceConnectionFactory(new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        }

        @Bean
        StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory) {
            return new StringRedisTemplate(factory);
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
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
        for (String table : List.of("audit_log", "patient", "user_institution", "`user`", "institution", "patient_number_counter")) {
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

    @EnabledIfEnvironmentVariable(named = "SEC2_REPRO", matches = "true")
    @Test
    @DisplayName("N9 수정 전 보류 자기 기관 환자의 건강보험 자격 조회는 외부 서버를 한 번 부른다")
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


    @EnabledIfEnvironmentVariable(named = "SEC2_REPRO", matches = "true")
    @Test
    @DisplayName("R1 재현 이름 없는 FHIR 환자 검색에는 다른 기관 환자가 나오지 않는다")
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

    @EnabledIfEnvironmentVariable(named = "SEC2_REPRO", matches = "true")
    @Test
    @DisplayName("R2 재현 다른 기관 환자의 FHIR 환자 자원은 404 이다")
    void fhirReadOfOtherInstitutionIsHidden() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/fhir/Patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).as("보안 FHIR 단건 404").isEqualTo(404);
        assertThat(response.body()).as("보안 이름 비노출").doesNotContain(HOME_NAME_A);
    }


    @EnabledIfEnvironmentVariable(named = "SEC2_REPRO", matches = "true")
    @Test
    @DisplayName("R4 재현 다른 기관 환자의 건강보험 자격 조회는 외부 서버를 부르지 않는다")
    void healthInsuranceForOtherInstitutionNeverLeavesServer() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA + "/health-insurance", token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 0회 실제 상태 " + response.statusCode()).isZero();
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
    }

    @EnabledIfEnvironmentVariable(named = "SEC2_REPRO", matches = "true")
    @Test
    @DisplayName("R4 재현 다른 기관 환자의 전체 자격 조회도 외부 서버를 부르지 않는다")
    void allQualificationsForOtherInstitutionNeverLeavesServer() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA, token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 0회 실제 상태 " + response.statusCode()).isZero();
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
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
