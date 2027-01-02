package com.sleekydz86.app.tenant;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.junit.jupiter.api.extension.ExtendWith;
import com.sleekydz86.core.testsupport.ClickHouseTarget;
import com.sleekydz86.core.testsupport.EnabledOnClickHouseTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.app.testsupport.StatisticsLoad;
import com.sleekydz86.core.file.storage.DocumentObjectStorage;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;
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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
@ExtendWith(RejectionReasons.class)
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

    static final ClickHouseTarget CLICKHOUSE = ClickHouseTarget.of("clickhouse/clickhouse-server:24.8");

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
        registry.add("emr.certificate-fee.diagnosis-amount", () -> 10000);
        registry.add("CLICKHOUSE_URL", CLICKHOUSE::getJdbcUrl);
        registry.add("CLICKHOUSE_USER", CLICKHOUSE::getUsername);
        registry.add("CLICKHOUSE_PASSWORD", CLICKHOUSE::getPassword);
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
        for (String migration : List.of("create_ai_review_item_table", "create_payment_recovery_attempt_table",
                "create_survey_manager_grant_table", "create_statistics_result_use_tables")) {
            new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                    new org.springframework.core.io.FileSystemResource(MigrationSql.upgrade(migration))).execute(dataSource);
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
        for (String table : List.of("professional_account", "medical_license", "medical_professional", "medical_opinion", "payment", "examination_result", "examination_journal", "blood_bank", "examination_schedule", "examination", "equipment", "audit_log", "contract_relay", "contract", "ai_review_item", "finance_permission_grant", "survey_manager_grant",
                "finance_permission_denial", "message", "attendance", "doctor_treatment", "leave_history", "`leave`", "recess", "prescription", "in_treatments", "emergency_treatments", "out_treatments", "treatments", "check_in", "reservation", "patient", "user_institution", "employment_history", "`user`", "institution", "patient_number_counter")) {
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
        opens("/api/patient?page=0&size=50", token(otherStaff, "STAFF", OTHER));

        // when
        HttpResponse<String> response = post("/api/patient/register", forged, registerBody("합성라", SYNTHETIC_RRN_FORGED, 4));

        // then
        assertThat(response.statusCode()).as("보안 기관 없음 403").isEqualTo(403);
        assertThat(patientCount(HOME)).as("보안 위조 기관 저장 없음").isEqualTo(homeBefore);
        assertThat(patientCount(OTHER)).as("보안 다른 소속 기관으로 대체 저장 없음").isEqualTo(otherBefore);
    }

    @Test
    @DisplayName("C2 소속에 없는 기관 코드를 넣은 토큰의 등록은 다른 소속 기관으로 대체되지 않고 거부된다")
    void forgedClaimRegistrationIsRejectedWithoutSubstitution() throws Exception {
        // given
        String forged = token(otherStaff, "STAFF", HOME);
        int totalBefore = patientCount(null);
        opens("/api/patient?page=0&size=50", token(otherStaff, "STAFF", OTHER));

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
        assertThat(put("/api/patient/" + otherPatient, token, "{\"patientAddress\":\"합성시 수정구\"}").statusCode()).as("자기 병원 환자 수정").isEqualTo(200);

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
        opens("/api/patient?page=0&size=50", token(homeStaff, "STAFF", HOME));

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
        opens("/api/patient/" + homePatientA, adminOf(HOME));
        opens("/api/patient?page=0&size=50", adminOf(HOME));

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
        opens("/api/patient/" + homePatientA, valid);

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, tampered);

        // then
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate").orElse("")).as("토큰이 틀려서 막힘").contains("invalid_token");
        assertThat(response.body()).doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R6 소속이 없는 사용자는 토큰에 기관 코드를 넣어도 그 기관 환자를 볼 수 없다")
    void memberlessUserWithClaimIsDenied() throws Exception {
        // given
        assertThat(storedInstitution(homePatientA)).as("환경 확인 환자 기관").isEqualTo(HOME);
        String token = token(memberlessStaff, "STAFF", HOME);
        opens("/api/patient/" + homePatientA, token(homeStaff, "STAFF", HOME));

        // when
        HttpResponse<String> response = get("/api/patient/" + homePatientA, token);

        // then
        assertThat(response.statusCode()).as("보안 소속 없는 사용자 차단").isEqualTo(403);
        assertThat(response.body()).as("보안 주민번호 비노출").doesNotContain(SYNTHETIC_HOME_RRN_A);
    }

    @Test
    @DisplayName("R6 소속도 토큰 기관도 없는 사용자는 기관 소유 환자 목록을 받지 못한다")
    void userWithoutAnyInstitutionGetsNoPatients() throws Exception {
        // given
        String token = token(memberlessStaff, "STAFF", null);
        opens("/api/patient?page=0&size=50", token(homeStaff, "STAFF", HOME));

        // when
        HttpResponse<String> response = get("/api/patient?page=0&size=50", token);

        // then
        assertThat(response.statusCode()).as("보안 기관 없는 요청 차단").isEqualTo(403);
    }


    @Test
    @DisplayName("R3 다른 기관 원무 직원이 환자 번호로 상세를 부르면 404 이고 주민번호가 나가지 않는다")
    void otherInstitutionDetailByPathIsHidden() throws Exception {
        // given
        assertThat(storedInstitution(homePatientA)).as("환경 확인 환자 기관").isEqualTo(HOME);
        String token = token(otherStaff, "STAFF", OTHER);
        opens("/api/patient/" + homePatientA, token(homeStaff, "STAFF", HOME));
        opens("/api/patient/" + otherPatient, token);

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
        assertThat(post("/api/patient/detail?patientNo=" + otherPatient, token, "").statusCode()).as("자기 병원 환자 조회").isEqualTo(200);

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
        opens("/fhir/Patient/" + homePatientA, token(homeStaff, "STAFF", HOME));
        opens("/fhir/Patient/" + otherPatient, token);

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
        opens("/api/qualification/patient/" + otherPatient + "/health-insurance", token);
        int before = QUALIFICATION.totalHits();
        assertThat(before).as("자기 병원 환자 조회는 외부 서버를 부름").isPositive();

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA + "/health-insurance", token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 늘지 않음 실제 상태 " + response.statusCode()).isEqualTo(before);
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
    }

    @Test
    @DisplayName("R4 다른 기관 환자의 전체 자격 조회도 외부 서버를 부르지 않는다")
    void allQualificationsForOtherInstitutionNeverLeavesServer() throws Exception {
        // given
        String token = token(otherStaff, "STAFF", OTHER);
        opens("/api/qualification/patient/" + otherPatient, token);
        int before = QUALIFICATION.totalHits();
        assertThat(before).as("자기 병원 환자 조회는 외부 서버를 부름").isPositive();

        // when
        HttpResponse<String> response = get("/api/qualification/patient/" + homePatientA, token);

        // then
        assertThat(QUALIFICATION.totalHits()).as("보안 외부 전송 늘지 않음 실제 상태 " + response.statusCode()).isEqualTo(before);
        assertThat(response.statusCode()).as("보안 다른 기관 404").isEqualTo(404);
    }

    private void opens(String path, String token) throws Exception {
        assertThat(get(path, token).statusCode()).as("막기 전에 정상 요청이 성공해야 함").isEqualTo(200);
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
        opens("/api/contract/relay/patient/" + homePatientA, adminOf(HOME));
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

    @Test
    @DisplayName("진료와 처방 엑셀은 원무 직원이 어떤 조건으로 직접 요청해도 403 이고 정한 역할만 받으며 막힌 요청은 조회 기록을 남기지 않는다")
    void clinicalExcelIsClosedToReception() throws Exception {
        // given
        seedWork();
        Map<String, String> tokens = tokensByRole();
        String today = java.time.LocalDate.now().toString();
        Map<String, List<String>> allowed = new LinkedHashMap<>();
        for (String condition : List.of("", "?startDate=" + today + "&endDate=" + today, "?patientNo=" + homePatientA, "?doctorId=" + homeDoctor)) {
            allowed.put("/api/treatment/export" + condition, List.of("DOCTOR", "ADMIN", "NURSE"));
            allowed.put("/api/prescription/export" + condition, List.of("DOCTOR", "ADMIN", "NURSE", "PHARMACIST"));
        }
        List<Integer> others = new ArrayList<>();
        List<HttpResponse<String>> reception = new ArrayList<>();

        // when
        for (String path : allowed.keySet()) {
            reception.add(get(path, tokens.get("STAFF")));
        }
        List<String> recorded = jdbc.queryForList("SELECT entity_type FROM audit_log WHERE action_type = 'READ' AND user_id = ?", String.class, homeStaff);
        Map<String, List<String>> passed = rolesThatPass(allowed.keySet(), tokens, others);

        // then
        assertThat(reception).hasSize(8).allSatisfy(response -> {
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).doesNotContain("spreadsheet");
            assertThat(response.headers().firstValue("Content-Disposition")).isEmpty();
            assertThat(response.body()).doesNotStartWith("PK").doesNotContain(HOME_NAME_A);
        });
        assertThat(recorded).doesNotContain("Treatment", "Prescription");
        assertThat(passed).isEqualTo(allowed);
        assertThat(others).containsOnly(403);
    }

    @Test
    @DisplayName("허용된 직원이 받은 진료와 처방 엑셀에는 자기 병원 환자만 있고 다른 병원의 환자나 의사를 고르면 404 이며 받은 것만 조회 기록이 남는다")
    void clinicalExcelHoldsOwnInstitutionOnly() throws Exception {
        // given
        seedWork();
        java.time.LocalDate today = java.time.LocalDate.now();
        String range = "startDate=" + today.minusDays(1) + "&endDate=" + today;
        String recorded = "export:date-range:" + today.minusDays(1) + "~" + today;
        Map<String, String> entities = Map.of("/api/treatment/export?", "Treatment", "/api/prescription/export?", "Prescription");
        String home = token(homeDoctor, "DOCTOR", HOME);
        String other = token(otherDoctor, "DOCTOR", OTHER);

        for (Map.Entry<String, String> export : entities.entrySet()) {
            // when
            List<List<String>> homeRows = sheetRows(export.getKey() + range, home);
            List<List<String>> otherRows = sheetRows(export.getKey() + range, other);
            List<Integer> refused = List.of(get(export.getKey() + "patientNo=" + otherPatient, home).statusCode(),
                    get(export.getKey() + "doctorId=" + otherDoctor, home).statusCode(),
                    get(export.getKey() + "patientNo=" + homePatientA, other).statusCode(),
                    get(export.getKey() + range, token(otherStaff, "STAFF", OTHER)).statusCode(),
                    get(export.getKey() + range, adminOf(null)).statusCode());

            // then
            assertThat(homeRows.subList(1, homeRows.size())).as(export.getKey()).hasSize(HOME_ROWS)
                    .allSatisfy(row -> assertThat(row).contains(String.valueOf(homePatientA), HOME_NAME_A));
            assertThat(otherRows.subList(1, otherRows.size())).as(export.getKey()).hasSize(OTHER_ROWS)
                    .allSatisfy(row -> assertThat(row).contains(String.valueOf(otherPatient), OTHER_NAME));
            assertThat(refused).as(export.getKey()).containsExactly(404, 404, 404, 403, 403);
            assertThat(readTargets(export.getValue(), homeDoctor)).containsExactly(recorded);
            assertThat(readTargets(export.getValue(), otherDoctor)).containsExactly(recorded);
            assertThat(readTargets(export.getValue(), otherStaff)).isEmpty();
        }
    }

    @Test
    @DisplayName("의료 문서 목록과 발급 이력은 문서마다 정한 역할만 실제 요청으로 열 수 있고 소견서 작성은 의사만 되며 문서 취소는 간호사와 약사와 의무기록에게 403 이다")
    void medicalDocumentsFollowRole() throws Exception {
        // given
        seedWork();
        Map<String, String> tokens = tokensByRole();
        Map<String, Set<String>> allowed = new LinkedHashMap<>();
        allowed.put("/api/medical-documents?kind=PRESCRIPTION", Set.of("DOCTOR", "NURSE", "PHARMACIST", "ADMIN"));
        allowed.put("/api/medical-documents?kind=OPINION", Set.of("DOCTOR", "NURSE", "STAFF", "ADMIN"));
        allowed.put("/api/medical-documents?kind=CERTIFICATE", Set.of("DOCTOR", "NURSE", "STAFF", "ADMIN"));
        allowed.put("/api/medical-documents?kind=VISIT_CONFIRMATION", Set.of("DOCTOR", "NURSE", "STAFF", "ADMIN"));
        allowed.put("/api/medical-documents?kind=FEE_DETAIL", Set.of("STAFF", "ADMIN"));
        allowed.put("/api/medical-documents?kind=EXAM_RESULT", Set.of("DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN"));
        allowed.put("/api/medical-documents/history", Set.of("DOCTOR", "NURSE", "PHARMACIST", "STAFF", "MEDICAL_RECORDS", "ADMIN"));

        for (Map.Entry<String, Set<String>> each : allowed.entrySet()) {
            for (Map.Entry<String, String> token : tokens.entrySet()) {
                // when
                HttpResponse<String> response = get(each.getKey(), token.getValue());

                // then
                assertThat(response.statusCode()).as(each.getKey() + " " + token.getKey())
                        .isEqualTo(each.getValue().contains(token.getKey()) ? 200 : 403);
                assertThat(response.body()).doesNotContain(OTHER_NAME);
            }
        }
        for (Map.Entry<String, String> token : tokens.entrySet()) {
            if (!Set.of("DOCTOR", "ADMIN").contains(token.getKey())) {
                assertThat(send("/api/opinions?treatmentId=1", token.getValue(), "{\"diagnosis\":\"감기\",\"diagnosisKind\":\"FINAL\",\"content\":\"양호\"}").statusCode())
                        .as("소견서 작성 " + token.getKey()).isEqualTo(403);
                assertThat(send("/api/signed-documents/1/cancel", token.getValue(), "{\"reason\":\"잘못 발급\"}").statusCode())
                        .as("문서 취소 " + token.getKey()).isEqualTo("STAFF".equals(token.getKey()) ? 404 : 403);
            }
        }
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        assertThat(send("/api/opinions?treatmentId=" + treatment, token(homeDoctor, "DOCTOR", HOME),
                "{\"diagnosis\":\"감기\",\"diagnosisKind\":\"FINAL\",\"content\":\"양호\"}").statusCode()).as("담당의의 소견서 작성").isBetween(200, 201);
    }

    @Test
    @DisplayName("원무는 의사가 서명한 문서를 실제 요청으로 취소할 수 없고 변경 전 내역서는 관리자와 원무도 받거나 인쇄할 수 없으며 다른 병원에는 없는 문서로 보인다")
    void endedAndSignedDocumentsAreGuarded() throws Exception {
        // given
        jdbc.update("INSERT INTO staff_signature (intt_cd, user_id, version_no, method, object_key, sha256, size_bytes, created_at) "
                + "VALUES (?, ?, 1, 'DRAW', 'signatures/T001/guard.png', REPEAT('a', 64), 10, NOW(6))", HOME, homeDoctor);
        Long signature = jdbc.queryForObject("SELECT MAX(signature_id) FROM staff_signature", Long.class);
        jdbc.update("INSERT INTO signed_document (intt_cd, document_kind, source_id, version_no, patient_no, status, active_source, content_sha256, sign_method, "
                + "signature_id, signer_id, signer_name, license_number, institution_name, signed_at, issued_by, issuer_name) "
                + "VALUES (?, 'OPINION', 1, 1, ?, 'ISSUED', 'T001:OPINION:1', REPEAT('b', 64), 'IMAGE', ?, ?, '정해인', '10001', '한빛병원', NOW(6), ?, '정해인')",
                HOME, homePatientA, signature, homeDoctor, homeDoctor);
        Long signed = jdbc.queryForObject("SELECT MAX(signed_id) FROM signed_document", Long.class);
        jdbc.update("INSERT INTO signed_document (intt_cd, document_kind, source_id, version_no, patient_no, status, active_source, content_sha256, sign_method, "
                + "institution_name, signed_at, issued_by, issuer_name) "
                + "VALUES (?, 'FEE_DETAIL', 1, 1, ?, 'ISSUED', 'T001:FEE_DETAIL:1', REPEAT('c', 64), 'NONE', '한빛병원', NOW(6), ?, '최지우')",
                HOME, homePatientA, homeStaff);
        Long ended = jdbc.queryForObject("SELECT MAX(signed_id) FROM signed_document", Long.class);
        java.io.ByteArrayOutputStream paper = new java.io.ByteArrayOutputStream();
        try (org.apache.pdfbox.pdmodel.PDDocument page = new org.apache.pdfbox.pdmodel.PDDocument()) {
            page.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            page.save(paper);
        }
        jdbc.update("INSERT INTO signed_document_file (signed_id, file_format, object_key, sha256, size_bytes) VALUES (?, 'PDF', 'signed/guard.pdf', SHA2(?, 256), ?)",
                ended, paper.toByteArray(), paper.size());
        org.mockito.Mockito.when(documentObjectStorage.get("signed/guard.pdf")).thenReturn(paper.toByteArray());
        String desk = token(homeStaff, "STAFF", HOME);
        String otherDesk = token(otherStaff, "STAFF", OTHER);
        assertThat(get("/api/signed-documents/" + ended + "/file?format=pdf", desk).statusCode()).isEqualTo(200);
        assertThat(send("/api/signed-documents/print", desk, "{\"signedIds\":[" + ended + "]}").statusCode()).isEqualTo(200);
        opens("/api/signed-documents/" + ended + "/pages", desk);
        jdbc.update("UPDATE signed_document SET status = 'SUPERSEDED', active_source = NULL, ended_at = NOW(6), ended_by = ?, cancel_reason = '진료비 수정' WHERE signed_id = ?",
                homeStaff, ended);

        // when
        HttpResponse<String> cancelled = send("/api/signed-documents/" + signed + "/cancel", desk, "{\"reason\":\"잘못 발급\"}");

        // then
        assertThat(cancelled.statusCode()).isEqualTo(403);
        for (String token : List.of(desk, adminOf(HOME))) {
            HttpResponse<String> file = get("/api/signed-documents/" + ended + "/file?format=pdf", token);
            assertThat(file.statusCode()).isEqualTo(400);
            assertThat(file.body()).contains("변경 전");
            assertThat(send("/api/signed-documents/print", token, "{\"signedIds\":[" + ended + "]}").statusCode()).isEqualTo(400);
        }
        assertThat(get("/api/signed-documents/" + ended + "/file?format=pdf", otherDesk).statusCode()).isEqualTo(404);
        assertThat(get("/api/signed-documents/" + ended + "/pages", otherDesk).statusCode()).isEqualTo(404);
        assertThat(send("/api/signed-documents/" + ended + "/cancel", otherDesk, "{\"reason\":\"잘못 발급\"}").statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForList("SELECT status FROM signed_document ORDER BY signed_id", String.class)).containsExactly("ISSUED", "SUPERSEDED");
        assertThat(send("/api/signed-documents/" + signed + "/cancel", token(homeDoctor, "DOCTOR", HOME), "{\"reason\":\"잘못 발급\"}").statusCode())
                .as("근무하는 의사의 취소").isBetween(200, 204);
    }

    @Test
    @DisplayName("면허 승인과 끝내기와 상태 변경은 시스템 관리자만 되고 본인 확인은 의사와 모든 권한을 가진 시스템 관리자 말고는 403 이다")
    void licenseFollowsRole() throws Exception {
        // given
        seedWork();

        for (Map.Entry<String, String> token : tokensByRole().entrySet()) {
            boolean admin = token.getKey().equals("ADMIN");
            boolean doctor = token.getKey().equals("DOCTOR");

            // when then
            assertThat(get("/api/license-links", token.getValue()).statusCode()).as("목록 " + token.getKey()).isEqualTo(admin ? 200 : 403);
            assertThat(get("/api/my-license", token.getValue()).statusCode()).as("내 면허 " + token.getKey()).isEqualTo(doctor || admin ? 204 : 403);
            if (!admin) {
                assertThat(send("/api/license-links/1/approve", token.getValue(), "{}").statusCode()).as("승인 " + token.getKey()).isEqualTo(403);
                assertThat(send("/api/license-links/1/close", token.getValue(), "{\"reason\":\"확인 필요\"}").statusCode())
                        .as("끝내기 " + token.getKey()).isEqualTo(403);
            }
            if (!doctor && !admin) {
                assertThat(send("/api/my-license/1/confirm", token.getValue(), "{\"password\":\"Sign!2345\"}").statusCode())
                        .as("본인 확인 " + token.getKey()).isEqualTo(403);
            }
        }
        String password = java.util.UUID.randomUUID().toString();
        jdbc.update("UPDATE `user` SET password = ? WHERE id = ?", passwordEncoder.encode(password), homeDoctor);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        List<Integer> rightful = new ArrayList<>();
        rightful.add(send("/api/users/" + homeDoctor + "/license", adminOf(HOME), "{\"licenseKind\":\"DOCTOR\",\"licenseNumber\":\"10001\"}").statusCode());
        Long link = jdbc.queryForObject("SELECT MAX(link_id) FROM professional_account", Long.class);
        rightful.add(send("/api/my-license/" + link + "/confirm", doctor, "{\"password\":\"" + password + "\"}").statusCode());
        rightful.add(send("/api/license-links/" + link + "/approve", adminOf(HOME), "{}").statusCode());
        rightful.add(send("/api/license-links/" + link + "/close", adminOf(HOME), "{\"reason\":\"확인 필요\"}").statusCode());
        assertThat(rightful).as("의사 본인과 시스템 관리자가 차례대로 하면 모두 성공").containsExactly(204, 200, 204, 204);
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
        opens("/api/users/" + homeStaff, adminOf(HOME));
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
        assertThat(post("/api/users/" + homeDoctor + "/reset-password", adminOf(HOME), "{\"newPassword\":\"Abcd1234!@\"}").statusCode())
                .as("시스템 관리자의 초기화").isBetween(200, 204);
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
        assertThat(post("/api/admin/ai/review-items/" + homeItem + "/decision", adminOf(HOME), "{\"approve\":true,\"note\":\"확인\"}").statusCode())
                .as("그 병원을 고른 관리자의 처리").isEqualTo(200);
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
        assertThat(post("/api/users/" + homeDoctor + "/activate", adminOf(HOME), "").statusCode()).as("시스템 관리자의 해제").isBetween(200, 204);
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
        List<Integer> own = List.of(get("/api/contract/7001", staff).statusCode(),
                post("/api/contract/7001/deactivate", adminOf(HOME), "").statusCode(),
                post("/api/contract/7001/activate", adminOf(HOME), "").statusCode(),
                post("/api/contract/relay", adminOf(HOME), relay.formatted(7010)).statusCode());
        int unselected = post("/api/contract/create", adminOf(null), created.replace("7010", "7011")).statusCode();

        // then
        assertThat(list).contains("한빛상사").doesNotContain("가온물산").doesNotContain("이전상사");
        assertThat(search).contains("한빛상사").doesNotContain("이전상사");
        assertThat(hidden).containsOnly(404);
        assertThat(own).as("자기 병원 계약처에는 같은 요청이 성공").allMatch(status -> status >= 200 && status < 300);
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
        assertThat(foreignBody.statusCode()).isEqualTo(404);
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
        assertThat(post("/api/check-in/" + waiting + "/complete", token(homeStaff, "STAFF", HOME), "").statusCode())
                .as("담당의를 배정한 뒤의 접수 완료").isBetween(200, 204);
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
        opens(path, token(homeDoctor, "DOCTOR", HOME));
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

    @Test
    @DisplayName("휴진 승인 취소는 그 병원의 승인 권한자만 사유를 적어 할 수 있고 승인 기록과 취소 이력이 함께 남는다")
    void leaveCancelNeedsApproverAndKeepsHistory() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        String approver = token(homeStaff, "STAFF", HOME);
        Long leaveId = leave(homeDoctor, HOME, day, "PENDING");
        Long own = leave(homeStaff, HOME, day, "APPROVED");
        String path = "/api/attendance/leave/" + leaveId;
        String reason = "{\"reason\":\"학회 일정 변경\"}";
        Long leaveClerk = user("leave-clerk", "STAFF", HOME);
        membership(leaveClerk, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        grantPermission(otherStaff, OTHER, "LEAVE_APPROVE");

        // when
        int withoutRight = put(path + "/cancel", approver, reason).statusCode();
        grantPermission(homeStaff, HOME, "LEAVE_APPROVE");
        int beforeApproval = put(path + "/cancel", approver, reason).statusCode();
        int approved = put(path + "/approve", approver, "").statusCode();
        int doctor = put(path + "/cancel", token(homeDoctor, "DOCTOR", HOME), reason).statusCode();
        int otherHospital = put(path + "/cancel", token(otherStaff, "STAFF", OTHER), reason).statusCode();
        int historyWithoutRight = get(path + "/history", token(leaveClerk, "STAFF", HOME)).statusCode();
        int otherHistory = get(path + "/history", token(otherStaff, "STAFF", OTHER)).statusCode();
        int ownLeave = put("/api/attendance/leave/" + own + "/cancel", approver, reason).statusCode();
        int blank = put(path + "/cancel", approver, "{\"reason\":\" \"}").statusCode();
        int blocked = reserve(approver, homePatientA, homeDoctor, day + " 10:00").statusCode();
        List<Integer> together = new ArrayList<>();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.Callable<Integer> cancelling = () -> put(path + "/cancel", approver, reason).statusCode();
        for (var call : pool.invokeAll(List.of(cancelling, cancelling))) {
            together.add(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
        }
        pool.shutdown();
        int freed = reserve(approver, homePatientA, homeDoctor, day + " 10:00").statusCode();
        JsonNode history = json.readTree(get(path + "/history", approver).body()).path("data");

        // then
        assertThat(List.of(withoutRight, doctor, ownLeave, historyWithoutRight)).containsOnly(403);
        assertThat(otherHospital).isEqualTo(404);
        assertThat(otherHistory).isEqualTo(404);
        assertThat(List.of(beforeApproval, blank, blocked)).containsOnly(400);
        assertThat(approved).isEqualTo(200);
        assertThat(together).containsExactlyInAnyOrder(200, 400);
        assertThat(freed).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT status FROM `leave` WHERE leave_id = ?", String.class, leaveId)).isEqualTo("CANCELLED");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).path("action").asText()).isEqualTo("APPROVED");
        assertThat(history.get(1).path("action").asText()).isEqualTo("CANCELLED");
        assertThat(history.get(1).path("reason").asText()).isEqualTo("학회 일정 변경");
        assertThat(history.get(1).path("actorName").asText()).isNotBlank();
        assertThat(history.get(1).path("occurredAt").asText()).isNotBlank();
        assertThat(jdbc.queryForList("SELECT CONCAT(action_type, ':', user_id) FROM audit_log WHERE entity_type = 'Leave' AND entity_id = ? ORDER BY id",
                String.class, leaveId)).containsExactly("APPROVE:" + homeStaff, "CANCEL:" + homeStaff);
        assertThat(jdbc.queryForObject("SELECT after_data FROM audit_log WHERE entity_type = 'Leave' AND action_type = 'CANCEL'", String.class))
                .contains("학회 일정 변경");
    }

    @Test
    @DisplayName("승인된 휴진을 취소해도 따로 등록한 휴진 시간이 겹치면 그 시간의 예약과 배정은 계속 막고 다른 시간은 풀린다")
    void leaveCancelKeepsSeparateHoursBlocked() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDate day = now.toLocalDate().plusDays(1);
        checkedIn(homeDoctor, HOME, now.minusMinutes(1));
        Long leaveId = leave(homeDoctor, HOME, now.toLocalDate(), "APPROVED");
        jdbc.update("UPDATE `leave` SET end_date = ? WHERE leave_id = ?", day, leaveId);
        recess(homeDoctor, HOME, now.minusHours(1), now.plusHours(1));
        recess(homeDoctor, HOME, day.atTime(14, 0), day.atTime(16, 0));

        // when
        int cancelled = put("/api/attendance/leave/" + leaveId + "/cancel", adminOf(HOME), "{\"reason\":\"일정 변경\"}").statusCode();
        int insideHours = reserve(staff, homePatientA, homeDoctor, day + " 15:00").statusCode();
        int outsideHours = reserve(staff, homePatientA, homeDoctor, day + " 10:00").statusCode();
        List<Long> candidates = doctors.availableDoctorIds(HOME, department);
        int chosen = checkIn(staff, homePatientA, homeDoctor, department, null).statusCode();
        jdbc.update("DELETE FROM recess");
        List<Long> afterHours = doctors.availableDoctorIds(HOME, department);
        int chosenAfter = checkIn(staff, homePatientA, homeDoctor, department, null).statusCode();

        // then
        assertThat(cancelled).isEqualTo(200);
        assertThat(List.of(insideHours, chosen)).containsOnly(400);
        assertThat(candidates).isEmpty();
        assertThat(afterHours).containsExactly(homeDoctor);
        assertThat(List.of(outsideHours, chosenAfter)).containsOnly(201);
    }

    @Test
    @DisplayName("휴진 승인 취소가 진행 중이면 예약은 기다렸다가 취소된 결과대로 저장된다")
    void leaveCancelInProgressMakesReservationWait() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        Long leaveId = leave(homeDoctor, HOME, day, "APPROVED");
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        List<Integer> result = duringLeaveChange("UPDATE `leave` SET status = 'CANCELLED' WHERE leave_id = " + leaveId,
                () -> reserve(staff, homePatientA, homeDoctor, day + " 10:00").statusCode());

        // then
        assertThat(result).containsExactly(201);
    }

    @Test
    @DisplayName("진료 등록과 담당의 변경은 휴진 중인 의사를 거절하고 다른 병원 휴진과 지나간 휴진 시간은 막지 않는다")
    void leaveBlocksNewTreatmentDoctor() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        String doctor = token(second, "DOCTOR", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        Long visit = assignedCheckIn(homePatientA, second, department, "COMPLETED");
        leave(second, OTHER, now.toLocalDate(), "APPROVED");
        recess(second, HOME, now.minusHours(2), now.minusHours(1));
        recess(homeDoctor, HOME, now.minusHours(1), now.plusHours(1));

        // when
        HttpResponse<String> blocked = treat(doctor, visit, homePatientA, homeDoctor);
        int created = treat(doctor, visit, homePatientA, second).statusCode();
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
        HttpResponse<String> changed = put("/api/treatment/" + treatment, doctor, "{\"handoverReason\":\"오후 수술\",\"revisionNo\":0,\"doctorId\":" + homeDoctor + "}");
        Long kept = jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, treatment);
        jdbc.update("DELETE FROM recess WHERE user_id = ?", homeDoctor);
        int changedAfter = put("/api/treatment/" + treatment, doctor, "{\"handoverReason\":\"오후 수술\",\"revisionNo\":0,\"doctorId\":" + homeDoctor + "}").statusCode();

        // then
        assertThat(blocked.statusCode()).isEqualTo(400);
        assertThat(blocked.body()).contains("휴진");
        assertThat(List.of(created, changedAfter)).allMatch(status -> status < 300);
        assertThat(changed.statusCode()).isEqualTo(400);
        assertThat(changed.body()).contains("휴진");
        assertThat(kept).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM treatments", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("이미 시작한 진료는 담당의가 휴진이어도 기록 저장과 완료가 되고 휴진 전에 본 의사로 바로잡을 수 있다")
    void leaveNeverBlocksStartedTreatment() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        Long visit = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        assertThat(treat(doctor, visit, homePatientA, homeDoctor).statusCode()).isLessThan(300);
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
        assertThat(post("/api/treatment/" + treatment + "/start", doctor, "").statusCode()).isLessThan(300);
        jdbc.update("UPDATE treatments SET treatment_start_time = ? WHERE treatment_id = ?", now.minusHours(2), treatment);
        recess(homeDoctor, HOME, now.minusHours(1), now.plusHours(1));
        recess(second, HOME, now.minusHours(1), now.plusHours(1));

        // when
        int saved = put("/api/treatment/" + treatment, doctor, "{\"comment\":\"경과 확인\",\"revisionNo\":0,\"doctorId\":" + homeDoctor + "}").statusCode();
        int corrected = put("/api/treatment/" + treatment, doctor, "{\"handoverReason\":\"오후 수술\",\"revisionNo\":1,\"doctorId\":" + second + "}").statusCode();
        recess(homeDoctor, HOME, now.minusHours(3), now.minusHours(1));
        int wrong = put("/api/treatment/" + treatment, doctor, "{\"handoverReason\":\"복귀\",\"revisionNo\":2,\"doctorId\":" + homeDoctor + "}").statusCode();
        String finished = "{\"comment\":\"완료\",\"revisionNo\":2}";
        int former = post("/api/treatment/" + treatment + "/complete", doctor, finished).statusCode();
        int completed = post("/api/treatment/" + treatment + "/complete", token(second, "DOCTOR", HOME), finished).statusCode();

        // then
        assertThat(List.of(saved, corrected, completed)).allMatch(status -> status < 300);
        assertThat(wrong).isEqualTo(400);
        assertThat(former).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT CONCAT(treatment_status, ':', treatment_doc) FROM treatments WHERE treatment_id = ?",
                String.class, treatment)).isEqualTo("COMPLETED:" + second);
    }

    @Test
    @DisplayName("휴진 승인 전에 배정된 접수는 진료 전이면 표시만 되고 담당 간호사와 관리자만 다른 의사로 바꿀 수 있다")
    void leaveMarksEarlierAssignmentsAndAllowsReassign() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        Long nurse = user("leave-nurse", "NURSE", HOME);
        membership(nurse, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", department, nurse);
        checkedIn(second, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        String staff = token(homeStaff, "STAFF", HOME);
        String nurseToken = token(nurse, "NURSE", HOME);
        Long waiting = assignedCheckIn(homePatientA, homeDoctor, department, "PENDING");
        Long accepted = assignedCheckIn(homePatientB, homeDoctor, department, "COMPLETED");
        Long pendingTreatment = treatmentOf(accepted, homePatientB, homeDoctor, "PENDING");
        Long begun = assignedCheckIn(homePatientB, homeDoctor, department, "COMPLETED");
        treatmentOf(begun, homePatientB, homeDoctor, "IN_PROGRESS");
        Long pending = leave(homeDoctor, HOME, java.time.LocalDate.now(), "PENDING");

        // when
        int early = post("/api/check-in/" + waiting + "/reassign", nurseToken, reassign(second)).statusCode();
        List<Long> before = markedCheckIns(nurseToken);
        put("/api/attendance/leave/" + pending + "/approve", adminOf(HOME), "");
        List<Long> marked = markedCheckIns(nurseToken);
        List<Long> forAdmin = markedCheckIns(adminOf(HOME));
        JsonNode listed = json.readTree(get("/api/check-in?patientNo=" + homePatientB, staff).body());
        List<Long> kept = jdbc.queryForList("SELECT DISTINCT user_id FROM check_in", Long.class);
        int byStaff = post("/api/check-in/" + waiting + "/reassign", staff, reassign(second)).statusCode();
        int toSameDoctor = post("/api/check-in/" + waiting + "/reassign", nurseToken, reassign(homeDoctor)).statusCode();
        int startedVisit = post("/api/check-in/" + begun + "/reassign", nurseToken, reassign(second)).statusCode();
        int byNurse = post("/api/check-in/" + waiting + "/reassign", nurseToken, reassign(second)).statusCode();
        int again = post("/api/check-in/" + waiting + "/reassign", nurseToken, reassign(second)).statusCode();
        int byAdmin = post("/api/check-in/" + accepted + "/reassign", adminOf(HOME), reassign(second)).statusCode();

        // then
        assertThat(early).isEqualTo(409);
        assertThat(before).isEmpty();
        assertThat(marked).containsExactlyInAnyOrder(waiting, accepted);
        assertThat(forAdmin).containsExactlyInAnyOrder(waiting, accepted);
        for (JsonNode row : listed) {
            assertThat(row.path("doctorOnLeave").asBoolean()).isEqualTo(row.path("checkInId").asLong() == accepted);
        }
        assertThat(kept).containsExactly(homeDoctor);
        assertThat(byStaff).isEqualTo(403);
        assertThat(List.of(toSameDoctor, startedVisit)).containsOnly(400);
        assertThat(List.of(byNurse, byAdmin)).allMatch(status -> status < 300);
        assertThat(again).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, pendingTreatment)).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT user_id FROM check_in WHERE check_in_id = ?", Long.class, begun)).isEqualTo(homeDoctor);
        assertThat(markedCheckIns(nurseToken)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM check_in_assignment_history WHERE action = 'REASSIGNED' AND check_in_id IN (?, ?, ?)",
                Integer.class, waiting, accepted, begun)).isEqualTo(2);
    }

    @Test
    @DisplayName("재배정과 진료 시작이 한꺼번에 들어와도 시작한 진료의 담당의는 바뀌지 않거나 바뀐 뒤에 시작된다")
    void leaveReassignAndStartNeverCross() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        checkedIn(second, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        leave(homeDoctor, HOME, java.time.LocalDate.now(), "APPROVED");
        String admin = adminOf(HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);
        List<Integer> statuses = new ArrayList<>();

        // when
        for (int round = 0; round < 9; round++) {
            int order = round % 3;
            jdbc.update("DELETE FROM treatments");
            jdbc.update("DELETE FROM check_in");
            Long visit = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
            Long treatment = treatmentOf(visit, homePatientA, homeDoctor, "PENDING");
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            List<Integer> pair = new ArrayList<>();
            for (var call : pool.invokeAll(List.<java.util.concurrent.Callable<Integer>>of(
                    () -> {
                        Thread.sleep(order == 2 ? 300 : 0);
                        return post("/api/check-in/" + visit + "/reassign", admin, reassign(second)).statusCode();
                    },
                    () -> {
                        Thread.sleep(order == 1 ? 300 : 0);
                        return post("/api/treatment/" + treatment + "/start", doctor, "").statusCode();
                    }))) {
                pair.add(call.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            pool.shutdown();
            statuses.addAll(pair);
            if (order == 1) {
                assertThat(pair.get(0)).isEqualTo(204);
            }
            if (order == 2) {
                assertThat(pair.get(0)).isEqualTo(400);
            }
            Long expected = pair.get(0) < 300 ? second : homeDoctor;
            assertThat(jdbc.queryForObject("SELECT CONCAT(c.user_id, ':', t.treatment_doc) FROM check_in c JOIN treatments t ON t.check_in_id = c.check_in_id",
                    String.class)).isEqualTo(expected + ":" + expected);
        }

        // then
        assertThat(statuses).allMatch(status -> status < 500);
    }

    @Test
    @DisplayName("진료 시작이 저장되는 중이면 재배정은 기다렸다가 거절되고 담당의는 그대로다")
    void leaveReassignWaitsForStartingTreatment() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        checkedIn(second, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        leave(homeDoctor, HOME, java.time.LocalDate.now(), "APPROVED");
        Long visit = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        Long treatment = treatmentOf(visit, homePatientA, homeDoctor, "PENDING");
        String admin = adminOf(HOME);

        // when
        int reassigned = whileLocked("SELECT treatment_id FROM treatments WHERE treatment_id = " + treatment + " FOR UPDATE",
                "UPDATE treatments SET treatment_status = 'IN_PROGRESS' WHERE treatment_id = " + treatment,
                () -> post("/api/check-in/" + visit + "/reassign", admin, reassign(second)).statusCode());

        // then
        assertThat(reassigned).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT user_id FROM check_in WHERE check_in_id = ?", Long.class, visit)).isEqualTo(homeDoctor);
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, treatment)).isEqualTo(homeDoctor);
    }

    @Test
    @DisplayName("접수가 바뀌는 중이면 진료 등록은 기다렸다가 바뀐 접수 상태를 보고 거절되거나 만들어진다")
    void leaveTreatmentCreationWaitsForCheckIn() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        Long visit = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        String doctor = token(second, "DOCTOR", HOME);

        // when
        int cancelled = whileLocked("SELECT check_in_id FROM check_in WHERE check_in_id = " + visit + " FOR UPDATE",
                "UPDATE check_in SET check_in_status = 'CANCELLED' WHERE check_in_id = " + visit,
                () -> treat(doctor, visit, homePatientA, second).statusCode());
        int createdWhileCancelled = jdbc.queryForObject("SELECT COUNT(*) FROM treatments", Integer.class);
        jdbc.update("UPDATE check_in SET check_in_status = 'COMPLETED' WHERE check_in_id = ?", visit);
        int created = whileLocked("SELECT check_in_id FROM check_in WHERE check_in_id = " + visit + " FOR UPDATE",
                "UPDATE check_in SET user_id = " + second + " WHERE check_in_id = " + visit,
                () -> treat(doctor, visit, homePatientA, second).statusCode());

        // then
        assertThat(cancelled).isEqualTo(400);
        assertThat(createdWhileCancelled).isZero();
        assertThat(created).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT CONCAT(c.user_id, ':', t.treatment_doc) FROM check_in c JOIN treatments t ON t.check_in_id = c.check_in_id",
                String.class)).isEqualTo(second + ":" + second);
    }

    @Test
    @DisplayName("휴진 승인이 진행 중이면 진료 등록과 담당의 변경과 진료 시간 등록은 기다렸다가 거절되고 승인 취소 요청도 차례를 기다린다")
    void leaveApprovalMakesTreatmentRequestsWait() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        String doctor = token(second, "DOCTOR", HOME);
        String admin = adminOf(HOME);
        java.time.LocalDate today = java.time.LocalDate.now();
        Long visit = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        Long other = assignedCheckIn(homePatientB, second, department, "COMPLETED");
        Long treatment = treatmentOf(other, homePatientB, second, "PENDING");
        Long leaveId = leave(homeDoctor, HOME, today, "PENDING");
        String approve = "UPDATE `leave` SET status = 'APPROVED' WHERE leave_id = " + leaveId;
        String undo = "UPDATE `leave` SET status = 'PENDING' WHERE leave_id = ?";

        // when
        List<Integer> created = duringLeaveChange(approve, () -> treat(doctor, visit, homePatientA, homeDoctor).statusCode());
        jdbc.update(undo, leaveId);
        List<Integer> changed = duringLeaveChange(approve,
                () -> put("/api/treatment/" + treatment, doctor, "{\"handoverReason\":\"오후 수술\",\"revisionNo\":0,\"doctorId\":" + homeDoctor + "}").statusCode());
        jdbc.update(undo, leaveId);
        List<Integer> timed = duringLeaveChange(approve, () -> treatmentTime(doctor, homeDoctor, today + " 10:00", today + " 10:30"));
        List<Integer> cancelled = duringLeaveChange("SELECT 1",
                () -> put("/api/attendance/leave/" + leaveId + "/cancel", admin, "{\"reason\":\"일정 변경\"}").statusCode());

        // then
        assertThat(List.of(created.get(0), changed.get(0), timed.get(0))).containsOnly(400);
        assertThat(cancelled).containsExactly(200);
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, treatment)).isEqualTo(second);
        assertThat(treatmentTime(doctor, homeDoctor, today + " 10:00", today + " 10:30")).isEqualTo(201);
        leave(homeStaff, HOME, today, "APPROVED");
        assertThat(treatmentTime(doctor, homeStaff, today + " 10:00", today + " 10:30")).isEqualTo(201);
    }

    @Test
    @DisplayName("오래된 완료 접수는 담당의가 휴진이어도 재배정할 수 없고 진료 담당의가 다르면 그 진료의 의사는 바꾸지 않는다")
    void leaveReassignKeepsOldVisitsAndOtherDoctors() throws Exception {
        // given
        Long department = departmentOf(homeDoctor);
        Long second = secondDoctor(department);
        checkedIn(second, HOME, java.time.LocalDateTime.now().minusMinutes(1));
        String admin = adminOf(HOME);
        leave(homeDoctor, HOME, java.time.LocalDate.now(), "APPROVED");
        Long old = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        Long oldTreatment = treatmentOf(old, homePatientA, homeDoctor, "PENDING");
        jdbc.update("UPDATE check_in SET check_in_date = DATE_SUB(NOW(6), INTERVAL 30 DAY), checkin_day = DATE_SUB(CURDATE(), INTERVAL 30 DAY) WHERE check_in_id = ?", old);
        Long mixed = assignedCheckIn(homePatientB, homeDoctor, department, "COMPLETED");
        Long mixedTreatment = treatmentOf(mixed, homePatientB, homeStaff, "PENDING");

        // when
        int oldResult = post("/api/check-in/" + old + "/reassign", admin, reassign(second)).statusCode();
        int mixedResult = post("/api/check-in/" + mixed + "/reassign", admin, reassign(second)).statusCode();

        // then
        assertThat(oldResult).isEqualTo(400);
        assertThat(mixedResult).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, oldTreatment)).isEqualTo(homeDoctor);
        assertThat(jdbc.queryForObject("SELECT user_id FROM check_in WHERE check_in_id = ?", Long.class, mixed)).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, mixedTreatment)).isEqualTo(homeStaff);
    }

    private int treatmentTime(String token, Long userId, String start, String end) throws Exception {
        return post("/api/schedule/register", token, "{\"patientNo\":" + homePatientA + ",\"userId\":" + userId
                + ",\"doctorTreatmentStart\":\"" + start + "\",\"doctorTreatmentEnd\":\"" + end + "\"}").statusCode();
    }

    private List<Long> markedCheckIns(String token) throws Exception {
        List<Long> marked = new ArrayList<>();
        for (JsonNode row : json.readTree(get("/api/check-in/assignments", token).body())) {
            if (row.path("doctorOnLeave").asBoolean()) {
                assertThat(row.path("canReassign").asBoolean()).isTrue();
                marked.add(row.path("checkInId").asLong());
            }
        }
        return marked;
    }

    private Long assignedCheckIn(Long patientNo, Long doctor, Long department, String status) {
        jdbc.update("INSERT INTO check_in (patient_no, user_id, department_id, check_in_date, checkin_day, check_in_status, intt_cd) "
                + "VALUES (?, ?, ?, NOW(6), CURDATE(), ?, ?)", patientNo, doctor, department, status, HOME);
        return jdbc.queryForObject("SELECT MAX(check_in_id) FROM check_in", Long.class);
    }

    private Long treatmentOf(Long checkInId, Long patientNo, Long doctor, String status) {
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, intt_cd) "
                + "VALUES (?, ?, ?, 'OUTPATIENT', ?, NOW(6), ?)", checkInId, patientNo, doctor, status, HOME);
        return jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
    }

    private HttpResponse<String> treat(String token, Long checkInId, Long patientNo, Long doctor) throws Exception {
        return post("/api/treatment", token, "{\"checkInId\":" + checkInId + ",\"patientNo\":" + patientNo
                + ",\"treatmentType\":\"OUTPATIENT\",\"doctorId\":" + doctor + "}");
    }

    private List<Integer> duringLeaveChange(String change, java.util.concurrent.Callable<Integer> request) throws Exception {
        return List.of(whileLocked("SELECT user_institution_id FROM user_institution WHERE user_id = " + homeDoctor + " FOR UPDATE", change, request));
    }

    private int whileLocked(String lock, String change, java.util.concurrent.Callable<Integer> request) throws Exception {
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery(lock).close();
                statement.execute(change);
                var call = pool.submit(request);
                Thread.sleep(1500);
                assertThat(call.isDone()).as("휴진 변경이 끝나기 전에는 기다림").isFalse();
                connection.commit();
                return call.get(30, java.util.concurrent.TimeUnit.SECONDS);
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
    @DisplayName("전광판 검사 대기는 자기 병원의 오늘 예정만 세고 일지만 있으면 결과 대기이며 결과가 있거나 취소한 진료의 예정은 뺀다")
    void doctorBoardCountsExaminationWaitingOfOwnInstitutionOnly() throws Exception {
        // given
        seedWork();
        String staff = token(homeStaff, "STAFF", HOME);
        List<Long> treatments = jdbc.queryForList("SELECT treatment_id FROM treatments WHERE intt_cd = ? ORDER BY treatment_id", Long.class, HOME);
        Long otherTreatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, OTHER);
        jdbc.update("UPDATE treatments SET treatment_status = 'CANCELLED' WHERE treatment_id = ?", treatments.get(2));
        Long ct = examinationItem("흉부 CT", "CT", HOME);
        Long mri = examinationItem("뇌 MRI", "MRI", HOME);
        Long otherCt = examinationItem("복부 CT", "CT", OTHER);
        java.time.LocalDate today = java.time.LocalDate.now();
        examinationSchedule(ct, homePatientA, treatments.get(0), homeDoctor, today, HOME);
        examinationSchedule(mri, homePatientA, treatments.get(0), homeDoctor, today, HOME);
        examinationSchedule(ct, homePatientA, treatments.get(1), homeDoctor, today, HOME);
        examinationSchedule(ct, homePatientA, treatments.get(2), homeDoctor, today, HOME);
        examinationSchedule(mri, homePatientA, treatments.get(1), homeDoctor, today.minusDays(1), HOME);
        examinationSchedule(otherCt, otherPatient, otherTreatment, otherDoctor, today, OTHER);
        jdbc.update("INSERT INTO equipment (equipment_location, equipment_manufacturer, equipment_name, equipment_product_number, "
                + "equipment_state, intt_cd, created_date, last_modified_date) VALUES ('1층', '한빛의료', 'CT 장비', 'EQ-1', '정상', ?, NOW(6), NOW(6))", HOME);
        jdbc.update("INSERT INTO examination_journal (equipment_id, examination_id, patient_no, treatment_id, user_id, examination_time, "
                + "intt_cd, created_date, last_modified_date) SELECT MAX(equipment_id), ?, ?, ?, ?, NOW(6), ?, NOW(6), NOW(6) FROM equipment",
                ct, homePatientA, treatments.get(0), homeDoctor, HOME);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_date, examination_result, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, ?, '정상', ?, NOW(6), NOW(6))",
                ct, homePatientA, treatments.get(1), today, HOME);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_result, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, '정상', ?, ?, ?)",
                mri, homePatientA, treatments.get(0), HOME, today.minusDays(1).atTime(9, 0), today.minusDays(1).atTime(9, 0));

        // when
        JsonNode ctBefore = examBoardOf(staff, "CT");
        JsonNode mriBefore = examBoardOf(staff, "MRI");
        JsonNode otherCtBoard = examBoardOf(token(otherStaff, "STAFF", OTHER), "CT");
        String body = get("/api/doctor-board", staff).body();
        jdbc.update("UPDATE examination_journal SET cancelled_at = NOW(6) WHERE examination_id = ?", ct);
        jdbc.update("UPDATE examination_result SET cancelled_at = NOW(6) WHERE examination_id = ?", ct);
        JsonNode ctAfterCancel = examBoardOf(staff, "CT");

        // then
        assertThat(ctBefore.path("waiting")).isEmpty();
        assertThat(ctBefore.path("resultWaiting")).hasSize(1);
        assertThat(mriBefore.path("waiting")).hasSize(1);
        assertThat(mriBefore.path("resultWaiting")).isEmpty();
        assertThat(otherCtBoard.path("waiting")).hasSize(1);
        assertThat(body).contains("합*가").doesNotContain(HOME_NAME_A, OTHER_NAME, "흉부 CT", "복부 CT");
        assertThat(ctAfterCancel.path("waiting")).hasSize(2);
        assertThat(ctAfterCancel.path("resultWaiting")).isEmpty();
    }

    private Long examinationItem(String name, String type, String institution) {
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES (?, ?, '영상의학과', 5000, ?, NOW(6), NOW(6))", name, type, institution);
        return jdbc.queryForObject("SELECT MAX(examination_id) FROM examination", Long.class);
    }

    private void examinationSchedule(Long examination, Long patientNo, Long treatment, Long doctor, java.time.LocalDate date,
                                     String institution) {
        jdbc.update("INSERT INTO examination_schedule (examination_id, patient_no, treatment_id, user_id, examination_date, intt_cd, "
                + "created_date, last_modified_date) VALUES (?, ?, ?, ?, ?, ?, NOW(6), NOW(6))",
                examination, patientNo, treatment, doctor, date, institution);
    }

    private JsonNode examBoardOf(String token, String type) throws Exception {
        HttpResponse<String> response = get("/api/doctor-board", token);
        assertThat(response.statusCode()).isEqualTo(200);
        for (JsonNode exam : json.readTree(response.body()).path("exams")) {
            if (exam.path("examinationType").asText().equals(type)) {
                return exam;
            }
        }
        throw new AssertionError("전광판에 검사 종류가 없습니다.");
    }

    private static final List<String> EXAMINATION_KINDS = List.of("schedule", "journal", "result", "blood-bank");

    @Test
    @DisplayName("다른 환자로 적힌 예정과 일지와 결과와 혈액은행 기록이 남아 있어도 전광판은 진료의 환자만 세고 그 기록은 그대로 둔다")
    void doctorBoardSkipsRecordsOfAnotherPatient() throws Exception {
        // given
        seedWork();
        String staff = token(homeStaff, "STAFF", HOME);
        Long treatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        jdbc.update("UPDATE treatments SET treatment_status = 'IN_PROGRESS', treatment_end_time = NULL WHERE treatment_id = ?", treatment);
        Long mri = examinationItem("뇌 MRI", "MRI", HOME);
        Long equipment = equipmentItem();
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        examinationSchedule(mri, homePatientB, treatment, homeDoctor, now.toLocalDate(), HOME);
        JsonNode onlyWrongSchedule = examBoardOf(staff, "MRI");
        examinationSchedule(mri, homePatientA, treatment, homeDoctor, now.toLocalDate(), HOME);
        jdbc.update("INSERT INTO examination_journal (equipment_id, examination_id, patient_no, treatment_id, user_id, examination_time, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                equipment, mri, homePatientB, treatment, homeDoctor, now, HOME, now, now);
        jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, examination_date, examination_result, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, ?, '정상', ?, ?, ?)",
                mri, homePatientB, treatment, now.toLocalDate(), HOME, now, now);
        jdbc.update("INSERT INTO blood_bank (examination_id, patient_no, treatment_id, user_id, examination_time, blood_type, "
                + "intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, ?, ?, 'A', ?, ?, ?)",
                mri, homePatientB, treatment, homeDoctor, now, HOME, now, now);
        List<Map<String, Object>> wrongRecords = examinationRecordsOf(homePatientB);

        // when
        JsonNode waiting = examBoardOf(staff, "MRI");
        JsonNode doctorWaiting = board(staff);
        int journal = registerExamination("journal", mri, homePatientA, treatment).statusCode();
        JsonNode examined = examBoardOf(staff, "MRI");
        int result = registerExamination("result", mri, homePatientA, treatment).statusCode();
        JsonNode reported = examBoardOf(staff, "MRI");
        JsonNode doctorReported = board(staff);

        // then
        assertThat(onlyWrongSchedule.findValuesAsText("displayName")).isEmpty();
        assertThat(waiting.path("waiting").findValuesAsText("displayName")).containsExactly("합*가");
        assertThat(waiting.path("resultWaiting")).isEmpty();
        assertThat(doctorWaiting.path("inTreatmentCount").asInt()).isEqualTo(1);
        assertThat(doctorWaiting.path("resultWaiting")).isEmpty();
        assertThat(List.of(journal, result)).containsOnly(201);
        assertThat(examined.path("waiting")).isEmpty();
        assertThat(examined.path("resultWaiting").findValuesAsText("displayName")).containsExactly("합*가");
        assertThat(reported.findValuesAsText("displayName")).isEmpty();
        assertThat(doctorReported.path("resultWaiting")).hasSize(1);
        assertThat(wrongRecords).hasSize(EXAMINATION_KINDS.size());
        assertThat(examinationRecordsOf(homePatientB)).isEqualTo(wrongRecords);
    }

    @Test
    @DisplayName("예정과 일지와 결과와 혈액은행 등록은 환자가 진료의 환자와 다르면 400 이고 저장하지 않으며 다른 병원 것은 전처럼 404 이고 맞으면 저장한다")
    void examinationRegisterNeedsPatientOfTreatment() throws Exception {
        // given
        seedWork();
        Long treatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        Long foreignTreatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, OTHER);
        Long mri = examinationItem("뇌 MRI", "MRI", HOME);
        equipmentItem();
        List<HttpResponse<String>> mismatched = new ArrayList<>();
        List<Integer> foreign = new ArrayList<>();
        List<Integer> matched = new ArrayList<>();

        // when
        for (String kind : EXAMINATION_KINDS) {
            mismatched.add(registerExamination(kind, mri, homePatientB, treatment));
            foreign.add(registerExamination(kind, mri, otherPatient, treatment).statusCode());
            foreign.add(registerExamination(kind, mri, homePatientA, foreignTreatment).statusCode());
        }
        List<Integer> refusedRows = List.of(examinationRecordsOf(homePatientA).size(), examinationRecordsOf(homePatientB).size(),
                examinationRecordsOf(otherPatient).size());
        for (String kind : EXAMINATION_KINDS) {
            matched.add(registerExamination(kind, mri, homePatientA, treatment).statusCode());
        }

        // then
        for (HttpResponse<String> response : mismatched) {
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json.readTree(response.body()).path("message").asText()).isEqualTo("검사 환자는 진료 환자와 같아야 합니다.");
            assertThat(response.body()).doesNotContain(HOME_NAME_A, HOME_NAME_B);
        }
        assertThat(foreign).hasSize(EXAMINATION_KINDS.size() * 2).containsOnly(404);
        assertThat(refusedRows).containsOnly(0);
        assertThat(matched).hasSize(EXAMINATION_KINDS.size()).containsOnly(201);
        assertThat(examinationRecordsOf(homePatientA)).hasSize(EXAMINATION_KINDS.size());
        assertThat(examinationRecordsOf(homePatientB)).isEmpty();
    }

    private Long equipmentItem() {
        jdbc.update("INSERT INTO equipment (equipment_name, equipment_product_number, equipment_manufacturer, equipment_location, "
                + "equipment_state, intt_cd, created_date, last_modified_date) VALUES ('MRI 장비', 'EQ-2', '한빛의료', '1층', '정상', ?, NOW(6), NOW(6))", HOME);
        return jdbc.queryForObject("SELECT MAX(equipment_id) FROM equipment", Long.class);
    }

    private HttpResponse<String> registerExamination(String kind, Long examination, Long patientNo, Long treatment) throws Exception {
        java.time.LocalDateTime now = java.time.LocalDateTime.now().withNano(0);
        Long equipment = jdbc.queryForObject("SELECT MAX(equipment_id) FROM equipment", Long.class);
        return post("/api/examination/" + kind + "/register", token(homeDoctor, "DOCTOR", HOME), json.writeValueAsString(Map.of(
                "examinationId", examination, "patientNo", patientNo, "treatmentId", treatment, "userId", homeDoctor,
                "equipmentId", equipment, "examinationDate", now.toLocalDate().toString(), "examinationTime", now.toString(),
                "examinationResult", "정상", "bloodType", "A")));
    }

    private List<Map<String, Object>> examinationRecordsOf(Long patientNo) {
        List<Map<String, Object>> records = new ArrayList<>();
        for (String table : List.of("examination_schedule", "examination_journal", "examination_result", "blood_bank")) {
            records.addAll(jdbc.queryForList("SELECT * FROM " + table + " WHERE patient_no = ?", patientNo));
        }
        return records;
    }

    private static final Map<String, String> LIST_DOCUMENTS = Map.of("check-in", "CheckIn", "reservation", "Reservation",
            "treatment", "Treatment", "prescription", "Prescription", "payment", "Payment");
    private static final Set<String> CLINICAL_LISTS = Set.of("treatment", "prescription");

    @Test
    @DisplayName("접수와 예약과 진료와 처방과 수납 문서는 자기 병원 것만 담고 받을 때마다 조회 기록을 남긴다")
    void listDocumentsHoldOwnInstitutionOnly() throws Exception {
        // given
        seedListDocuments();
        String today = java.time.LocalDate.now().toString();
        String range = "/document?format=xlsx&startDate=" + today + "&endDate=" + today;
        Map<String, List<List<String>>> home = new LinkedHashMap<>();
        Map<String, List<List<String>>> other = new LinkedHashMap<>();
        Map<String, List<Integer>> refused = new LinkedHashMap<>();

        // when
        for (String list : LIST_DOCUMENTS.keySet()) {
            String reader = listReader(list, homeDoctor, homeStaff, HOME);
            home.put(list, sheetRows("/api/" + list + range, reader));
            other.put(list, sheetRows("/api/" + list + range, listReader(list, otherDoctor, otherStaff, OTHER)));
            refused.put(list, List.of(get("/api/" + list + range + "&patientNo=" + otherPatient, reader).statusCode(),
                    get("/api/" + list + range, adminOf(null)).statusCode()));
        }

        // then
        LIST_DOCUMENTS.forEach((list, entity) -> {
            assertThat(home.get(list)).as(list).hasSize(HOME_ROWS)
                    .allSatisfy(row -> assertThat(row).contains(String.valueOf(homePatientA), HOME_NAME_A));
            assertThat(other.get(list)).as(list).hasSize(OTHER_ROWS)
                    .allSatisfy(row -> assertThat(row).contains(String.valueOf(otherPatient), OTHER_NAME));
            assertThat(refused.get(list)).as(list).containsExactly(404, 403);
            assertThat(readTargets(entity, CLINICAL_LISTS.contains(list) ? homeDoctor : homeStaff)).as(list)
                    .containsExactly("export:xlsx:date-range:" + today + "~" + today);
        });
    }

    private String listReader(String list, Long doctor, Long staff, String institution) {
        return CLINICAL_LISTS.contains(list) ? token(doctor, "DOCTOR", institution) : token(staff, "STAFF", institution);
    }

    @Test
    @DisplayName("수납 문서는 본인 부담금이 정해지지 않은 수납을 금액 미확정으로 적고 그 금액은 빈칸으로 두며 화면과 같은 조건으로 거른다")
    void paymentDocumentTellsUndecidedAmount() throws Exception {
        // given
        seedListDocuments();
        List<Long> payments = jdbc.queryForList("SELECT payment_id FROM payment WHERE intt_cd = ? ORDER BY payment_id", Long.class, HOME);
        jdbc.update("UPDATE payment SET payment_status = 'UNPAID', payment_self_pay = NULL, payment_insurance_money = NULL, "
                + "payment_current_money = 0, payment_remain_money = NULL, payment_method = NULL WHERE payment_id = ?", payments.get(0));
        jdbc.update("UPDATE payment SET payment_status = 'UNPAID', payment_current_money = 0, payment_remain_money = 3000, "
                + "payment_method = NULL WHERE payment_id = ?", payments.get(1));
        String today = java.time.LocalDate.now().toString();
        String path = "/api/payment/document?format=xlsx&startDate=" + today + "&endDate=" + today;
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        List<List<String>> all = sheetRows(path, staff);
        List<List<String>> unpaid = sheetRows(path + "&status=UNPAID", staff);
        List<List<String>> undecided = sheetRows(path + "&amountUndecided=true", staff);
        List<List<String>> decided = sheetRows(path + "&amountUndecided=false", staff);
        List<List<String>> paid = sheetRows(path + "&status=PAID&amountUndecided=true", staff);
        List<List<String>> otherPatientOfHome = sheetRows(path + "&patientNo=" + homePatientB, staff);

        // then
        assertThat(all).extracting(row -> row.get(4)).containsExactly("금액 미확정", "미수납", "수납 완료");
        assertThat(all.get(0).subList(5, 11)).containsExactly("10,000", "", "", "0", "", "");
        assertThat(all.get(1).subList(5, 11)).containsExactly("10,000", "3,000", "7,000", "0", "3,000", "");
        assertThat(all.get(2).subList(5, 11)).containsExactly("10,000", "3,000", "7,000", "3,000", "0", "카드");
        assertThat(unpaid).extracting(row -> row.get(4)).containsExactly("금액 미확정", "미수납");
        assertThat(undecided).extracting(row -> row.get(4)).containsExactly("금액 미확정");
        assertThat(decided).extracting(row -> row.get(4)).containsExactly("미수납");
        assertThat(paid).extracting(row -> row.get(4)).containsExactly("수납 완료");
        assertThat(otherPatientOfHome.get(0).get(0)).isEqualTo("조회된 내용이 없습니다.");
    }

    @Test
    @DisplayName("목록 문서는 3,000건까지 만들고 하나라도 넘으면 기간을 줄이라고 400 으로 알리며 그때는 조회 기록을 남기지 않는다")
    void listDocumentStopsOverMaximumRows() throws Exception {
        // given
        jdbc.update("INSERT INTO check_in (patient_no, user_id, check_in_date, check_in_status, intt_cd) "
                + "WITH RECURSIVE n AS (SELECT 1 AS i UNION ALL SELECT i + 1 FROM n WHERE i < 1000) "
                + "SELECT ?, ?, NOW(6), 'COMPLETED', ? FROM n CROSS JOIN (SELECT 1 AS k UNION ALL SELECT 2 UNION ALL SELECT 3) m",
                homePatientA, homeDoctor, HOME);
        String today = java.time.LocalDate.now().toString();
        String path = "/api/check-in/document?format=xlsx&startDate=" + today + "&endDate=" + today;
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        List<List<String>> full = sheetRows(path, staff);
        assignedCheckIn(homePatientB, homeDoctor, null, "PENDING");
        HttpResponse<String> over = get(path, staff);
        List<List<String>> narrowed = sheetRows(path + "&status=PENDING", staff);

        // then
        assertThat(full).hasSize(3000);
        assertThat(over.statusCode()).isEqualTo(400);
        assertThat(json.readTree(over.body()).path("message").asText())
                .isEqualTo("한 번에 3,000건까지만 문서로 만들 수 있습니다. 기간을 줄여 주세요.");
        assertThat(narrowed).hasSize(1);
        assertThat(readTargets("CheckIn", homeStaff)).containsExactly("export:xlsx:date-range:" + today + "~" + today,
                "export:xlsx:date-range:" + today + "~" + today + ":status:PENDING");
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("진료 통계는 자기 병원의 접수만 09시부터 18시까지 시간마다 세고 완료와 미완료와 취소와 평균 시간과 진료과와 의사를 나누며 문서도 같은 값을 담는다")
    void visitStatisticsCountOwnInstitution() throws Exception {
        // given
        Long internal = departmentNamed("STAT-IM", "내과");
        Long surgery = departmentNamed("STAT-GS", "외과");
        java.time.LocalDate day = java.time.LocalDate.of(2026, 11, 30);
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(9, 5), "COMPLETED", homeDoctor, "COMPLETED", 10, 5);
        visit(HOME, homePatientB, homeDoctor, internal, day.atTime(9, 55), "COMPLETED", homeDoctor, "COMPLETED", 20, 15);
        visit(HOME, homePatientA, homeDoctor, surgery, day.atTime(9, 30), "PENDING", null, null, null, null);
        visit(HOME, homePatientA, homeStaff, surgery, day.atTime(10, 0), "COMPLETED", homeDoctor, "CANCELLED", 40, null);
        visit(HOME, homePatientB, homeStaff, surgery, day.atTime(10, 10), "PENDING", homeDoctor, "IN_PROGRESS", 30, null);
        visit(HOME, homePatientB, homeStaff, null, day.atTime(17, 59), "CANCELLED", null, null, null, null);
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(8, 59), "COMPLETED", homeDoctor, "COMPLETED", 1, 1);
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(18, 0), "COMPLETED", homeDoctor, "COMPLETED", 1, 1);
        visit(HOME, homePatientA, homeStaff, internal, day.plusDays(1).atStartOfDay(), "COMPLETED", homeDoctor, "COMPLETED", 1, 1);
        visit(OTHER, otherPatient, otherStaff, internal, day.atTime(9, 10), "COMPLETED", otherDoctor, "COMPLETED", 5, 5);
        collectStatistics();
        String path = "/api/treatment/visit-statistics";
        String daily = "?unit=DAILY&startDate=" + day + "&endDate=" + day;
        String staff = token(homeStaff, "STAFF", HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);

        // when
        JsonNode hours = json.readTree(get(path + daily, staff).body());
        JsonNode onlyInternal = json.readTree(get(path + daily + "&department=" + encode("내과"), staff).body());
        JsonNode month = json.readTree(get(path + "?unit=MONTHLY&startDate=2026-11-01&endDate=2026-11-30", staff).body());
        JsonNode year = json.readTree(get(path + "?unit=YEARLY&startDate=2026-01-01&endDate=2026-12-31", staff).body());
        JsonNode week = json.readTree(get(path + "?unit=PERIOD&startDate=2026-11-25&endDate=2026-12-01", staff).body());
        JsonNode others = json.readTree(get(path + daily, token(otherStaff, "STAFF", OTHER)).body());
        JsonNode doctors = json.readTree(get(path + "/doctors" + daily, doctor).body());
        List<List<String>> document = sheetRows(path + "/document" + daily + "&format=xlsx", staff);
        List<List<String>> doctorDocument = sheetRows(path + "/doctors/document" + daily + "&format=xlsx", doctor);
        jdbc.update("DELETE FROM treatments");
        jdbc.update("DELETE FROM check_in");
        jdbc.update("DELETE FROM department WHERE department_code IN ('STAT-IM', 'STAT-GS')");

        // then
        assertThat(counts(hours.path("total"))).isEqualTo("합계 6 2 2 2 33.3 20 10");
        assertThat(hours.path("periods")).hasSize(9);
        assertThat(counts(hours.path("periods").get(0))).isEqualTo("09:00 ~ 10:00 3 2 1 0 66.7 15 10");
        assertThat(counts(hours.path("periods").get(1))).isEqualTo("10:00 ~ 11:00 2 0 1 1 0.0 30 null");
        assertThat(counts(hours.path("periods").get(2))).isEqualTo("11:00 ~ 12:00 0 0 0 0 null null null");
        assertThat(counts(hours.path("periods").get(8))).isEqualTo("17:00 ~ 18:00 1 0 0 1 0.0 null null");
        assertThat(hours.path("departments")).extracting(row -> row.path("label").asText() + row.path("received").asInt())
                .containsExactly("외과3", "내과2", "미지정1");
        assertThat(hours.path("outsideHours").asInt()).isEqualTo(2);
        assertThat(counts(onlyInternal.path("total"))).isEqualTo("합계 2 2 0 0 100.0 15 10");
        assertThat(month.path("total").path("received").asInt()).isEqualTo(8);
        assertThat(month.path("periods")).hasSize(30);
        assertThat(month.path("periods").get(29).path("received").asInt()).isEqualTo(8);
        assertThat(year.path("periods").get(10).path("label").asText()).isEqualTo("11월");
        assertThat(year.path("periods").get(10).path("received").asInt()).isEqualTo(8);
        assertThat(week.path("periods")).extracting(row -> row.path("received").asInt()).containsExactly(0, 0, 0, 0, 0, 8, 1);
        assertThat(others.path("total").path("received").asInt()).isEqualTo(1);
        assertThat(doctors.path("doctors")).extracting(row -> row.path("label").asText() + " " + row.path("department").asText()
                + " " + row.path("received").asInt()).containsExactly("repro-home-doctor 외과 3", "repro-home-doctor 내과 2", "담당의 없음 미지정 1");
        assertThat(document.get(0)).containsExactly("09:00 ~ 10:00", "3", "2", "1", "0", "66.7%", "15분", "10분");
        assertThat(document.get(9)).containsExactly("합  계", "6", "2", "2", "2", "33.3%", "20분", "10분");
        assertThat(document.get(10).get(0)).isEqualTo("09:00 ~ 18:00 밖의 접수 2건은 넣지 않았습니다.");
        assertThat(doctorDocument.get(0)).startsWith("repro-home-doctor", "외과", "3");
        assertThat(readTargets("VisitStatistics", homeStaff)).containsExactly("export:xlsx:DAILY:" + day + "~" + day);
        assertThat(readTargets("VisitStatistics", homeDoctor)).containsExactly("doctors:DAILY:" + day + "~" + day,
                "export:xlsx:doctors:DAILY:" + day + "~" + day);
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("유형별 통계는 자기 병원 것만 종류마다 정한 때를 기준으로 09시부터 18시까지 세고 취소한 진료와 검사 결과는 빼며 문서도 같은 값을 담는다")
    void categoryStatisticsCountOwnInstitution() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.of(2026, 11, 30);
        Long internal = departmentNamed("STAT-IM", "내과");
        Long surgery = departmentNamed("STAT-GS", "외과");
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(9, 5), "COMPLETED", homeDoctor, "COMPLETED", 10, 5);
        visit(HOME, homePatientB, homeStaff, surgery, day.atTime(9, 30), "COMPLETED", homeDoctor, "CANCELLED", 10, null);
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(10, 0), "PENDING", null, null, null, null);
        visit(HOME, homePatientA, homeStaff, internal, day.atTime(11, 0), "COMPLETED", homeDoctor, "COMPLETED", 10, 5);
        visit(HOME, homePatientB, homeStaff, null, day.atTime(8, 0), "CANCELLED", null, null, null, null);
        visit(OTHER, otherPatient, otherStaff, internal, day.atTime(9, 10), "COMPLETED", otherDoctor, "COMPLETED", 5, 5);
        jdbc.update("UPDATE treatments SET treatment_type = 'INPATIENT' WHERE treatment_date = ?", day.atTime(11, 0));
        for (Object[] row : List.of(new Object[]{homePatientA, day.atTime(9, 30), "PENDING", HOME},
                new Object[]{homePatientA, day.atTime(10, 0), "CONFIRMED", HOME}, new Object[]{homePatientA, day.atTime(10, 30), "COMPLETED", HOME},
                new Object[]{homePatientB, day.atTime(17, 59), "CANCELLED", HOME}, new Object[]{homePatientB, day.atTime(18, 0), "PENDING", HOME},
                new Object[]{otherPatient, day.atTime(9, 10), "CONFIRMED", OTHER})) {
            jdbc.update("INSERT INTO reservation (patient_no, reservation_datetime, reservation_status, intt_cd) VALUES (?, ?, ?, ?)", row);
        }
        Long homeTreatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, HOME);
        Long otherTreatment = jdbc.queryForObject("SELECT MIN(treatment_id) FROM treatments WHERE intt_cd = ?", Long.class, OTHER);
        for (Object[] row : List.of(new Object[]{homeTreatment, homePatientA, homeDoctor, day.atTime(9, 10), "PENDING", HOME},
                new Object[]{homeTreatment, homePatientA, homeDoctor, day.atTime(9, 20), "DISPENSED", HOME},
                new Object[]{homeTreatment, homePatientA, homeDoctor, day.atTime(11, 0), "PRESCRIBED", HOME},
                new Object[]{homeTreatment, homePatientA, homeDoctor, day.atTime(12, 0), "CANCELLED", HOME},
                new Object[]{otherTreatment, otherPatient, otherDoctor, day.atTime(9, 10), "PENDING", OTHER})) {
            jdbc.update("INSERT INTO prescription (treatment_id, patient_no, prescription_doc, prescription_date, prescription_status, "
                    + "prescription_type, intt_cd) VALUES (?, ?, ?, ?, ?, 'OUTPATIENT', ?)", row);
        }
        Long mri = examinationItem("뇌 MRI", "MRI", HOME);
        Long ct = examinationItem("흉부 CT", "CT", HOME);
        Long otherMri = examinationItem("뇌 MRI", "MRI", OTHER);
        for (Object[] row : List.of(new Object[]{mri, homePatientA, homeTreatment, day.atTime(9, 30), null, HOME},
                new Object[]{mri, homePatientA, homeTreatment, day.atTime(10, 15), null, HOME},
                new Object[]{mri, homePatientA, homeTreatment, day.atTime(10, 20), day.atTime(10, 30), HOME},
                new Object[]{ct, homePatientA, homeTreatment, day.atTime(18, 0), null, HOME},
                new Object[]{otherMri, otherPatient, otherTreatment, day.atTime(9, 30), null, OTHER})) {
            jdbc.update("INSERT INTO examination_result (examination_id, patient_no, treatment_id, created_date, cancelled_at, intt_cd, "
                    + "examination_result) VALUES (?, ?, ?, ?, ?, ?, '정상')", row);
        }
        collectStatistics();
        String path = "/api/statistics/categories";
        String daily = "&unit=DAILY&startDate=" + day + "&endDate=" + day;
        String staff = token(homeStaff, "STAFF", HOME);
        Map<String, JsonNode> home = new LinkedHashMap<>();
        Map<String, Integer> other = new LinkedHashMap<>();

        // when
        for (String category : List.of("DEPARTMENT", "TREATMENT_TYPE", "RESERVATION", "EXAMINATION", "PRESCRIPTION")) {
            home.put(category, json.readTree(get(path + "?category=" + category + daily, staff).body()));
            other.put(category, json.readTree(get(path + "?category=" + category + daily, token(otherStaff, "STAFF", OTHER)).body())
                    .path("total").asInt());
        }
        int unselected = get(path + "?category=RESERVATION" + daily, adminOf(null)).statusCode();
        JsonNode year = json.readTree(get(path + "?category=DEPARTMENT&unit=YEARLY&startDate=2026-01-01&endDate=2026-12-31", staff).body());
        List<List<String>> sheet = sheetRows(path + "/document?category=RESERVATION" + daily + "&format=xlsx", staff);
        List<List<String>> document = rowsUnder("시  간", sheet);
        List<List<String>> yearDocument = rowsUnder("구  분", sheetRows(path + "/document?category=DEPARTMENT&unit=YEARLY&startDate=2026-01-01"
                + "&endDate=2026-12-31&format=xlsx", staff));
        jdbc.update("DELETE FROM examination_result");
        jdbc.update("DELETE FROM prescription");
        jdbc.update("DELETE FROM treatments");
        jdbc.update("DELETE FROM check_in");
        jdbc.update("DELETE FROM department WHERE department_code IN ('STAT-IM', 'STAT-GS')");

        // then
        assertThat(types(home.get("DEPARTMENT"))).containsExactly("내과 3", "외과 1");
        assertThat(home.get("DEPARTMENT").path("rows").get(0).path("counts")).extracting(value -> value.asInt()).containsExactly(1, 1);
        assertThat(types(home.get("TREATMENT_TYPE"))).containsExactly("외래 1", "입원 1", "응급 0");
        assertThat(types(home.get("RESERVATION"))).containsExactly("대기 중 1", "확인됨 1", "완료 1", "취소 1");
        assertThat(types(home.get("EXAMINATION"))).containsExactly("MRI 2");
        assertThat(types(home.get("PRESCRIPTION"))).containsExactly("대기 1", "처방 완료 1", "조제 완료 1", "취소 1");
        assertThat(home.values()).extracting(body -> body.path("outsideHours").asInt()).containsExactly(1, 0, 1, 1, 0);
        assertThat(home.values()).allSatisfy(body -> assertThat(body.path("rows")).hasSize(9));
        assertThat(other.values()).containsOnly(1);
        assertThat(unselected).isEqualTo(403);
        assertThat(types(year)).containsExactly("내과 3", "미지정 1", "외과 1");
        assertThat(year.path("rows").get(10).path("counts")).extracting(value -> value.asInt()).containsExactly(3, 1, 1);
        assertThat(document.get(0)).containsExactly("09:00 ~ 10:00", "1", "0", "0", "0", "1");
        assertThat(document.get(9)).containsExactly("합  계", "1", "1", "1", "1", "4");
        assertThat(document.get(10).get(0)).isEqualTo("예약한 날짜와 시각을 기준으로 오늘까지 셉니다. 09:00 ~ 18:00 밖의 1건은 넣지 않았습니다.");
        assertThat(sheet.stream().flatMap(List::stream)).anySatisfy(cell -> assertThat(cell)
                .matches("조회 기간: 2026-11-30 09:00 ~ 18:00 {6}\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}까지 반영"));
        assertThat(yearDocument.get(0).get(0)).isEqualTo("내과");
        assertThat(yearDocument.get(0).get(11)).isEqualTo("3");
        assertThat(yearDocument.get(3)).startsWith("합  계", "0").endsWith("5");
        assertThat(readTargets("CategoryStatistics", homeStaff)).containsExactly("export:xlsx:RESERVATION:DAILY:" + day + "~" + day,
                "export:xlsx:DEPARTMENT:YEARLY:2026-01-01~2026-12-31");
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("병원 업무 보고의 의사 통계는 자기 병원 의사의 첫 출근과 마지막 퇴근과 진료를 담고 원무가 받는 문서에는 들어가지 않는다")
    void businessReportHoldsDoctorWork() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.of(2026, 11, 30);
        Long resting = staffOf("report-doctor", "DOCTOR", HOME);
        visit(HOME, homePatientA, homeStaff, null, day.atTime(9, 5), "COMPLETED", homeDoctor, "COMPLETED", 10, 5);
        visit(HOME, homePatientB, homeStaff, null, day.atTime(10, 0), "COMPLETED", homeDoctor, "COMPLETED", 20, 75);
        visit(HOME, homePatientB, homeStaff, null, day.atTime(20, 0), "COMPLETED", homeDoctor, "COMPLETED", 1, 1);
        visit(OTHER, otherPatient, otherStaff, null, day.atTime(9, 10), "COMPLETED", otherDoctor, "COMPLETED", 5, 5);
        for (Object[] row : List.of(new Object[]{homeDoctor, "CHECK_IN", day.atTime(8, 43), HOME}, new Object[]{homeDoctor, "CHECK_OUT", day.atTime(12, 0), HOME},
                new Object[]{homeDoctor, "CHECK_IN", day.atTime(13, 0), HOME}, new Object[]{homeDoctor, "MEAL", day.atTime(17, 0), HOME},
                new Object[]{homeDoctor, "CHECK_OUT", day.atTime(18, 5), HOME}, new Object[]{homeDoctor, "CHECK_IN", day.atTime(6, 0), OTHER},
                new Object[]{resting, "CHECK_IN", day.atTime(9, 0), HOME}, new Object[]{homeStaff, "CHECK_IN", day.atTime(8, 0), HOME},
                new Object[]{otherDoctor, "CHECK_IN", day.atTime(8, 0), OTHER})) {
            jdbc.update("INSERT INTO attendance (user_id, attendance_type, attendance_time, intt_cd) VALUES (?, ?, ?, ?)", row);
        }
        collectStatistics();
        String path = "/api/statistics/business-report";
        String daily = "?unit=DAILY&startDate=" + day + "&endDate=" + day;
        String staff = token(homeStaff, "STAFF", HOME);
        String doctor = token(homeDoctor, "DOCTOR", HOME);

        // when
        JsonNode plain = json.readTree(get(path + daily, staff).body());
        JsonNode doctors = json.readTree(get(path + "/doctors" + daily, doctor).body());
        JsonNode month = json.readTree(get(path + "/doctors?unit=MONTHLY&startDate=2026-11-01&endDate=2026-11-30", doctor).body());
        List<String> plainDocument = sheetRows(path + "/document" + daily + "&format=xlsx", staff).stream().flatMap(List::stream).toList();
        List<List<String>> document = sheetRows(path + "/doctors/document" + daily + "&format=xlsx", doctor);

        // then
        assertThat(counts(plain.path("total"))).isEqualTo("합계 2 2 0 0 100.0 15 40");
        assertThat(plain.path("outsideHours").asInt()).isEqualTo(1);
        assertThat(plain.path("doctors").isNull()).isTrue();
        assertThat(doctors.path("doctors")).extracting(row -> row.path("name").asText() + " | " + row.path("work").asText() + " | "
                + row.path("completed").asInt() + " | " + row.path("treatmentMinutes").asInt() + " | " + row.path("waitMinutes").asText())
                .containsExactly("repro-home-doctor | 08:43 ~ 18:05 | 2 | 80 | 15", "report-doctor | 09:00 ~ | 0 | 0 | null");
        assertThat(month.path("doctors")).extracting(row -> row.path("work").asText() + row.path("completed").asInt())
                .containsExactly("1일3", "1일0");
        assertThat(plainDocument).contains("일별 병원 업무 보고", "( 2026년 11월 30일 월요일 )", "1. 진료과별 접수")
                .doesNotContain("2. 의사 통계", "repro-home-doctor");
        assertThat(document).anySatisfy(row -> assertThat(row).startsWith("2. 의사 통계"));
        assertThat(document).anySatisfy(row -> assertThat(row).containsExactly("repro-home-doctor", "08:43 ~ 18:05", "2", "1시간 20분", "15분", ""));
        assertThat(document).anySatisfy(row -> assertThat(row).containsExactly("report-doctor", "09:00 ~", "0", "0분", "-", ""));
        assertThat(readTargets("BusinessReport", homeStaff)).containsExactly("export:xlsx:DAILY:" + day + "~" + day);
        assertThat(readTargets("BusinessReport", homeDoctor)).containsExactly("doctors:DAILY:" + day + "~" + day,
                "doctors:MONTHLY:2026-11-01~2026-11-30", "export:xlsx:doctors:DAILY:" + day + "~" + day);
    }

    @Test
    @DisplayName("문서와 통계는 정한 역할에게만 주고 형식이나 종류나 기간이나 단위나 사유가 틀리면 400 이며 그때는 조회 기록을 남기지 않는다")
    void documentsFollowRolesAndRefuseWrongRequests() throws Exception {
        // given
        Map<String, String> tokens = tokensByRole();
        String today = java.time.LocalDate.now().toString();
        String range = "format=pdf&startDate=" + today + "&endDate=" + today;
        List<String> visits = List.of("STAFF", "DOCTOR", "ADMIN", "NURSE");
        Map<String, List<String>> allowed = new LinkedHashMap<>();
        allowed.put("/api/check-in/document?" + range, visits);
        allowed.put("/api/reservation/document?" + range, visits);
        allowed.put("/api/treatment/document?" + range, List.of("DOCTOR", "ADMIN", "NURSE"));
        allowed.put("/api/prescription/document?" + range, List.of("DOCTOR", "ADMIN", "NURSE", "PHARMACIST"));
        allowed.put("/api/payment/document?" + range, List.of("STAFF", "ADMIN"));
        allowed.put("/api/contract/document?format=pdf", List.of("STAFF", "ADMIN"));
        List<String> wrong = List.of(
                "/api/contract/document",
                "/api/contract/document?format=xls",
                "/api/treatment/analytics/daily/document?startDate=" + today + "&endDate=" + today,
                "/api/treatment/analytics/departments/document?format=xls",
                "/api/check-in/document?startDate=" + today + "&endDate=" + today,
                "/api/check-in/document?format=xls&startDate=" + today + "&endDate=" + today,
                "/api/check-in/document?" + range + "&reason=" + encode("가".repeat(201)),
                "/api/reservation/document?format=pdf&startDate=2026-12-01&endDate=2026-12-08",
                "/api/treatment/document?format=pdf",
                "/api/prescription/document?format=pdf&startDate=2026-12-02&endDate=2026-12-01",
                "/api/payment/document?format=pdf&startDate=2026-12-01&endDate=2026-12-30",
                "/api/tasks/statistics/document?format=pdf&startDate=2026-12-01&endDate=2026-12-08",
                "/api/treatment/visit-statistics?startDate=" + today + "&endDate=" + today,
                "/api/treatment/visit-statistics?unit=DAILY&startDate=2026-12-01&endDate=2026-12-02",
                "/api/treatment/visit-statistics/doctors/document?unit=PERIOD&format=pdf&startDate=2026-12-01&endDate=2026-12-08",
                "/api/statistics/categories?unit=DAILY&startDate=" + today + "&endDate=" + today,
                "/api/statistics/categories/document?category=PATIENT&unit=DAILY&" + range,
                "/api/statistics/business-report/document?unit=DAILY&startDate=" + today + "&endDate=" + today,
                "/api/statistics/business-report?unit=PERIOD&startDate=2026-12-01&endDate=2026-12-08",
                "/api/tasks/statistics?from=2026-12-02&to=2026-12-01",
                "/api/treatment/daily-counts",
                "/api/reservation/change-statistics?startDate=2026-12-01",
                "/api/reservation/change-statistics?startDate=2026-12-02&endDate=2026-12-01",
                "/api/treatment/analytics/summary?startDate=2026-12-02&endDate=2026-12-01",
                "/api/payment/analytics/daily?startDate=2025-01-01&endDate=2026-12-01");
        List<Integer> others = new ArrayList<>();
        List<HttpResponse<String>> refused = new ArrayList<>();

        // when
        for (String path : wrong) {
            refused.add(get(path, tokens.get("ADMIN")));
        }
        int auditsOfRefused = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE user_id = ? AND action_type = 'READ'", Integer.class, admin);
        Map<String, List<String>> passed = rolesThatPass(allowed.keySet(), tokens, others);

        // then
        assertThat(refused).extracting(HttpResponse::statusCode).containsOnly(400);
        for (HttpResponse<String> response : refused) {
            assertThat(json.readTree(response.body()).path("message").asText()).matches(".*[가-힣].*");
        }
        assertThat(auditsOfRefused).isZero();
        assertThat(passed).isEqualTo(allowed);
        assertThat(others).containsOnly(403);
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("통계와 통계 문서는 정한 역할에게만 주고 병원을 고르지 않은 관리자에게는 주지 않는다")
    void statisticsFollowRoles() throws Exception {
        // given
        collectStatistics();
        Map<String, String> tokens = tokensByRole();
        String today = java.time.LocalDate.now().toString();
        String range = "format=pdf&startDate=" + today + "&endDate=" + today;
        List<String> visits = List.of("STAFF", "DOCTOR", "ADMIN", "NURSE");
        List<String> statistics = List.of("STAFF", "DOCTOR", "ADMIN");
        List<String> doctors = List.of("DOCTOR", "ADMIN");
        List<String> payments = List.of("STAFF", "ADMIN");
        List<String> everyone = List.copyOf(tokens.keySet());
        Map<String, List<String>> allowed = new LinkedHashMap<>();
        allowed.put("/api/tasks/statistics?from=" + today + "&to=" + today, everyone);
        allowed.put("/api/tasks/statistics/document?" + range, everyone);
        allowed.put("/api/treatment/daily-counts?date=" + today, visits);
        allowed.put("/api/reservation/change-statistics?" + range, visits);
        allowed.put("/api/treatment/visit-statistics?unit=DAILY&" + range, statistics);
        allowed.put("/api/treatment/visit-statistics/document?unit=DAILY&" + range, statistics);
        allowed.put("/api/treatment/visit-statistics/doctors?unit=DAILY&" + range, doctors);
        allowed.put("/api/treatment/visit-statistics/doctors/document?unit=DAILY&" + range, doctors);
        allowed.put("/api/statistics/categories?category=DEPARTMENT&unit=DAILY&" + range, statistics);
        allowed.put("/api/statistics/categories/document?category=DEPARTMENT&unit=DAILY&" + range, statistics);
        allowed.put("/api/statistics/business-report?unit=DAILY&" + range, statistics);
        allowed.put("/api/statistics/business-report/document?unit=DAILY&" + range, statistics);
        allowed.put("/api/statistics/business-report/doctors?unit=DAILY&" + range, doctors);
        allowed.put("/api/statistics/business-report/doctors/document?unit=DAILY&" + range, doctors);
        for (String path : List.of("summary", "daily", "departments", "export/daily", "export/departments", "daily/document", "departments/document")) {
            allowed.put("/api/treatment/analytics/" + path + "?" + range, statistics);
        }
        for (String path : List.of("summary", "daily", "status", "receipts", "document", "export/daily", "export/status", "export/receipts")) {
            allowed.put("/api/payment/analytics/" + path + "?" + range, payments);
        }
        List<Integer> others = new ArrayList<>();
        List<Integer> unselected = new ArrayList<>();

        // when
        Map<String, List<String>> passed = rolesThatPass(allowed.keySet(), tokens, others);
        for (String path : allowed.keySet()) {
            unselected.add(get(path, adminOf(null)).statusCode());
        }

        // then
        assertThat(passed).isEqualTo(allowed);
        assertThat(others).containsOnly(403);
        assertThat(unselected).containsOnly(403);
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("하루 진료 건수와 예약 변경 통계와 업무 통계와 진료와 수납 분석은 자기 병원 것만 세고 언제까지 모은 자료인지 알린다")
    void otherStatisticsCountOwnInstitution() throws Exception {
        // given
        java.time.LocalDate day = java.time.LocalDate.of(2026, 11, 30);
        visit(HOME, homePatientA, homeStaff, null, day.atTime(9, 5), "COMPLETED", homeDoctor, "COMPLETED", 10, 5);
        visit(HOME, homePatientB, homeStaff, null, day.atTime(22, 0), "COMPLETED", homeDoctor, "PENDING", 0, null);
        visit(HOME, homePatientA, homeStaff, null, day.atTime(10, 0), "COMPLETED", homeDoctor, "CANCELLED", 0, null);
        visit(HOME, homePatientA, homeStaff, null, day.plusDays(1).atTime(9, 0), "COMPLETED", homeDoctor, "IN_PROGRESS", 0, null);
        visit(OTHER, otherPatient, otherStaff, null, day.atTime(9, 10), "COMPLETED", otherDoctor, "COMPLETED", 5, 5);
        for (Object[] row : List.of(new Object[]{homePatientA, day.atTime(9, 0), "CONFIRMED", null, HOME},
                new Object[]{homePatientA, day.atTime(10, 0), "CONFIRMED", day.atTime(8, 0), HOME},
                new Object[]{homePatientB, day.atTime(11, 0), "CANCELLED", day.atTime(8, 0), HOME},
                new Object[]{homePatientB, day.plusMonths(2).atTime(9, 0), "PENDING", null, HOME},
                new Object[]{otherPatient, day.atTime(9, 0), "CANCELLED", null, OTHER})) {
            jdbc.update("INSERT INTO reservation (patient_no, reservation_datetime, reservation_status, reservation_change_datetime, intt_cd) "
                    + "VALUES (?, ?, ?, ?, ?)", row);
        }
        for (Object[] row : List.of(new Object[]{HOME, "GENERAL", "OPEN", homeStaff, day.atTime(9, 0), null},
                new Object[]{HOME, "CALL", "DONE", homeStaff, day.minusDays(3).atTime(9, 0), day.atTime(10, 0)},
                new Object[]{HOME, "CALL", "OPEN", otherStaff, day.atTime(23, 59), null},
                new Object[]{OTHER, "GENERAL", "OPEN", otherStaff, day.atTime(9, 0), null})) {
            jdbc.update("INSERT INTO work_task (intt_cd, task_type, title, priority, status, assignee_user_id, created_by, created_at, "
                    + "updated_at, completed_at, version) VALUES (?, ?, '확인', 'NORMAL', ?, ?, 1, ?, NOW(6), ?, 0)", row);
        }
        for (Object[] row : List.of(new Object[]{"PAID", 10000, 3000, 0, HOME, "COMPLETED"},
                new Object[]{"UNPAID", 20000, 6000, 6000, HOME, "PENDING"},
                new Object[]{"UNPAID", 30000, null, null, HOME, "CANCELLED"},
                new Object[]{"UNPAID", 70000, 7000, 7000, OTHER, "COMPLETED"})) {
            jdbc.update("INSERT INTO payment (treatment_id, patient_no, payment_status, payment_total_amount, payment_self_pay, "
                    + "payment_remain_money, created_date, payment_date, received_checked, intt_cd) SELECT treatment_id, patient_no, ?, ?, ?, ?, "
                    + "treatment_date, TIMESTAMPADD(DAY, 1, treatment_date), 1, "
                    + "intt_cd FROM treatments WHERE intt_cd = ? AND treatment_status = ?", row);
        }
        collectStatistics();
        String staff = token(homeStaff, "STAFF", HOME);
        String range = "?startDate=" + day + "&endDate=" + day;

        // when
        JsonNode counts = json.readTree(get("/api/treatment/daily-counts?date=" + day, staff).body());
        JsonNode changes = json.readTree(get("/api/reservation/change-statistics?startDate=" + day + "&endDate=" + day.plusMonths(3), staff).body());
        JsonNode tasks = json.readTree(get("/api/tasks/statistics?from=" + day.minusDays(3) + "&to=" + day, staff).body());
        JsonNode treatments = json.readTree(get("/api/treatment/analytics/summary" + range, staff).body());
        JsonNode departments = json.readTree(get("/api/treatment/analytics/departments" + range, staff).body());
        JsonNode payments = json.readTree(get("/api/payment/analytics/daily" + range, staff).body());
        JsonNode paidDay = json.readTree(get("/api/payment/analytics/daily?startDate=" + day.plusDays(1) + "&endDate=" + day.plusDays(1), staff).body());
        JsonNode statuses = json.readTree(get("/api/payment/analytics/status" + range, staff).body());
        JsonNode otherPayments = json.readTree(get("/api/payment/analytics/summary" + range, token(otherStaff, "STAFF", OTHER)).body());
        jdbc.update("DELETE FROM work_task");

        // then
        assertThat(List.of("totalCount", "pendingCount", "inProgressCount", "completedCount", "cancelledCount"))
                .extracting(field -> counts.path(field).asInt()).containsExactly(3, 1, 0, 1, 1);
        assertThat(changes.path("days")).extracting(row -> row.path("date").asText() + " " + row.path("total").asInt() + " "
                + row.path("changed").asInt() + " " + row.path("cancelled").asInt()).containsExactly("2026-11-30 3 1 1", "2027-01-30 1 0 0");
        assertThat(List.of(tasks.path("created").asInt(), tasks.path("completed").asInt(), tasks.path("openOfCreated").asInt()))
                .containsExactly(3, 1, 2);
        assertThat(tasks.path("byAssignee")).extracting(row -> row.path("name").asText() + " " + row.path("assigned").asInt() + " "
                + row.path("completed").asInt()).containsExactly("repro-home-staff 2 1", "null 1 0");
        assertThat(tasks.path("daily")).extracting(row -> row.path("created").asInt()).containsExactly(1, 0, 0, 2);
        assertThat(List.of("treatmentCount", "uniquePatientCount", "totalMedicalFee"))
                .extracting(field -> treatments.path("data").path(field).asInt()).containsExactly(2, 2, 30000);
        assertThat(departments.path("data")).extracting(row -> row.path("departmentName").asText() + " " + row.path("treatmentCount").asInt()
                + " " + row.path("uniquePatientCount").asInt() + " " + row.path("totalMedicalFee").asInt()).containsExactly("미지정 2 2 30000");
        assertThat(payments.path("data")).extracting(row -> row.path("metricDate").asText() + " " + row.path("paymentCount").asInt() + " "
                + row.path("totalAmount").asInt() + " " + row.path("unpaidAmount").asInt()).containsExactly("2026-11-30 3 60000 6000");
        assertThat(paidDay.path("reflection").path("reflectedAt").asText()).isNotEmpty();
        assertThat(paidDay.path("data").isArray()).isTrue();
        assertThat(paidDay.path("data")).isEmpty();
        assertThat(statuses.path("data")).extracting(row -> row.path("paymentStatus").asText() + " " + row.path("paymentCount").asInt() + " "
                + row.path("unpaidAmount").asInt()).containsExactly("AMOUNT_UNDECIDED 1 0", "UNPAID 1 6000", "PAID 1 0");
        assertThat(List.of("paymentCount", "totalAmount", "unpaidAmount"))
                .extracting(field -> otherPayments.path("data").path(field).asInt()).containsExactly(1, 70000, 7000);
        assertThat(List.of(counts, changes, tasks, treatments, departments, payments, statuses)).allSatisfy(body -> {
            assertThat(java.time.LocalDateTime.parse(body.path("reflection").path("reflectedAt").asText()))
                    .isCloseTo(java.time.LocalDateTime.now(), org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MINUTES));
            assertThat(body.path("reflection").path("delayed").asBoolean()).isFalse();
        });
    }

    @Test
    @EnabledOnClickHouseTarget
    @DisplayName("실제 수납액과 환불액은 거래한 날에 자기 병원 것만 세고 취소한 청구액은 등록일에 따로 두며 끝까지 모으기 전에는 503 으로 답한다")
    void receiptsAreCountedOnTheDayMoneyMoved() throws Exception {
        // given
        java.time.LocalDate first = java.time.LocalDate.of(2026, 11, 10);
        java.time.LocalDate second = first.plusDays(1);
        java.time.LocalDate third = first.plusDays(2);
        Long split = settled(HOME, homePatientA, first, "PAID", 60000, 9000L, 9000L, third.atTime(10, 0));
        moved(HOME, split, "COLLECT", 2000, "CASH", first.atTime(23, 59));
        moved(HOME, split, "COLLECT", 3000, "CARD", second.atTime(0, 0));
        moved(null, split, "COLLECT", 4000, "CASH", third.atTime(10, 0));
        Long returned = settled(HOME, homePatientB, first, "REFUNDED", 30000, 6000L, 1000L, first.atTime(11, 0));
        moved(HOME, returned, "COLLECT", 6000, "CASH", first.atTime(11, 0));
        moved(HOME, returned, "REFUND", 5000, "CASH", third.atTime(9, 0));
        settled(HOME, homePatientA, first, "PAID", 10000, 0L, 0L, second.atTime(15, 0));
        settled(HOME, homePatientA, first, "PAID", 10000, 0L, 0L, null);
        settled(HOME, homePatientA, first, "PAID", 20000, 4000L, 4000L, first.atTime(12, 0));
        Long revisited = settled(HOME, homePatientB, first, "REFUNDED", 20000, 5000L, 2000L, first.atTime(13, 0));
        moved(HOME, revisited, "COLLECT", 5000, "CASH", first.atTime(13, 0));
        jdbc.update("UPDATE payment_transaction SET actor_id = NULL WHERE payment_id = ?", revisited);
        moved(HOME, revisited, "REFUND", 3000, "CASH", third.atTime(16, 0));
        settled(HOME, homePatientA, first, "CANCELLED", 70000, 7000L, 0L, null);
        settled(HOME, homePatientA, first, "UNPAID", 5000, 1000L, 0L, null);
        Long foreign = settled(OTHER, otherPatient, first, "PAID", 80000, 8000L, 8000L, second.atTime(9, 0));
        moved(OTHER, foreign, "COLLECT", 8000, "CASH", second.atTime(9, 0));
        collectStatistics();
        String staff = token(homeStaff, "STAFF", HOME);
        String range = "?startDate=" + first + "&endDate=" + third;

        // when
        JsonNode receipts = json.readTree(get("/api/payment/analytics/receipts" + range, staff).body());
        JsonNode others = json.readTree(get("/api/payment/analytics/receipts" + range, token(otherStaff, "STAFF", OTHER)).body());
        JsonNode billed = json.readTree(get("/api/payment/analytics/daily" + range, staff).body());
        JsonNode summary = json.readTree(get("/api/payment/analytics/summary" + range, staff).body());
        List<List<String>> file = sheetRows("/api/payment/analytics/export/receipts" + range, staff);
        CLICKHOUSE.jdbc().execute("TRUNCATE TABLE analytics_payment_result");
        CLICKHOUSE.jdbc().execute("INSERT INTO analytics_payment_result (basis, read_at, result_no, full_read_at) VALUES ('received-by-payment-date.v0', 9, 1, 9)");
        List<Integer> unfinished = List.of(get("/api/payment/analytics/receipts" + range, staff).statusCode(),
                get("/api/payment/analytics/export/receipts" + range, staff).statusCode(),
                get("/api/payment/analytics/summary" + range, staff).statusCode());

        // then
        assertThat(receipts.path("data").path("days")).extracting(CrossInstitutionAccessMySqlTest::moneyOf).containsExactly(
                "2026-11-10 2 8000 0 0 8000 0", "2026-11-11 1 3000 0 0 3000 1", "2026-11-12 1 4000 2 8000 -4000 0");
        assertThat(moneyOf(receipts.path("data"))).isEqualTo(" 4 15000 2 8000 7000 1");
        assertThat(List.of(receipts.path("data").path("recordMissingCount").asInt(-1), receipts.path("data").path("zeroPaidUndatedCount").asInt(-1)))
                .containsExactly(2, 1);
        assertThat(moneyOf(others.path("data"))).isEqualTo(" 1 8000 0 0 8000 0");
        assertThat(others.path("data").path("recordMissingCount").asInt(-1)).isZero();
        assertThat(billed.path("data")).extracting(row -> row.path("metricDate").asText() + " " + row.path("totalAmount").asInt() + " "
                + row.path("cancelledAmount").asInt() + " " + row.path("validAmount").asInt()).containsExactly("2026-11-10 225000 70000 155000");
        assertThat(List.of(summary.path("data").path("totalAmount").asInt(), summary.path("data").path("cancelledAmount").asInt(),
                summary.path("data").path("validAmount").asInt())).containsExactly(225000, 70000, 155000);
        assertThat(file).contains(List.of("2026-11-12", "1", "4000", "2", "8000", "-4000", "0"), List.of("합계", "4", "15000", "2", "8000", "7000", "1"));
        assertThat(unfinished).containsExactly(503, 503, 503);
    }

    private static String moneyOf(JsonNode row) {
        return row.path("metricDate").asText() + " " + row.path("receivedCount").asInt() + " " + row.path("receivedAmount").asInt() + " "
                + row.path("refundedCount").asInt() + " " + row.path("refundedAmount").asInt() + " " + row.path("netAmount").asInt() + " "
                + row.path("zeroPaidCount").asInt();
    }

    private Long settled(String institution, Long patientNo, java.time.LocalDate registered, String status, int total, Long selfPay, Long received,
                         java.time.LocalDateTime approved) {
        visit(institution, patientNo, institution.equals(HOME) ? homeStaff : otherStaff, null, registered.atTime(9, 0), "COMPLETED",
                institution.equals(HOME) ? homeDoctor : otherDoctor, "COMPLETED", 0, 5);
        jdbc.update("INSERT INTO payment (treatment_id, patient_no, payment_status, payment_total_amount, payment_self_pay, payment_current_money, "
                + "payment_remain_money, created_date, payment_date, approval_date, received_checked, intt_cd) "
                + "SELECT MAX(treatment_id), ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ? FROM treatments", patientNo, status, total, selfPay, received,
                selfPay - received, registered.atTime(9, 5), approved == null ? registered.atTime(9, 5) : approved, approved, institution);
        return jdbc.queryForObject("SELECT MAX(payment_id) FROM payment", Long.class);
    }

    private void moved(String institution, Long payment, String type, int amount, String method, java.time.LocalDateTime at) {
        jdbc.update("INSERT INTO payment_transaction (intt_cd, payment_id, transaction_type, amount, payment_method, actor_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                institution, payment, type, amount, method, homeStaff, at);
    }

    private Map<String, String> tokensByRole() {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("STAFF", token(homeStaff, "STAFF", HOME));
        tokens.put("DOCTOR", token(homeDoctor, "DOCTOR", HOME));
        tokens.put("ADMIN", adminOf(HOME));
        tokens.put("NURSE", token(staffOf("document-nurse", "NURSE", HOME), "NURSE", HOME));
        tokens.put("PHARMACIST", token(staffOf("document-pharmacist", "PHARMACIST", HOME), "PHARMACIST", HOME));
        return tokens;
    }

    private Map<String, List<String>> rolesThatPass(Iterable<String> paths, Map<String, String> tokens, List<Integer> others) throws Exception {
        Map<String, List<String>> passed = new LinkedHashMap<>();
        for (String path : paths) {
            passed.put(path, new ArrayList<>());
            for (Map.Entry<String, String> user : tokens.entrySet()) {
                int status = get(path, user.getValue()).statusCode();
                if (status == 200) {
                    passed.get(path).add(user.getKey());
                } else {
                    others.add(status);
                }
            }
        }
        return passed;
    }

    private void collectStatistics() throws Exception {
        StatisticsLoad.collect(dataSource, CLICKHOUSE);
    }

    private void seedListDocuments() {
        seedWork();
        jdbc.update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) "
                + "SELECT patient_no, user_id, check_in_date, 'CONFIRMED', intt_cd FROM check_in");
        jdbc.update("INSERT INTO payment (treatment_id, patient_no, payment_status, payment_total_amount, payment_self_pay, "
                + "payment_insurance_money, payment_current_money, payment_remain_money, payment_method, payment_date, received_checked, intt_cd) "
                + "SELECT treatment_id, patient_no, 'PAID', 10000, 3000, 7000, 3000, 0, 'CARD', NOW(6), 1, intt_cd FROM treatments");
    }

    private Long departmentNamed(String code, String name) {
        jdbc.update("INSERT INTO department (department_code, department_name) VALUES (?, ?)", code, name);
        return jdbc.queryForObject("SELECT id FROM department WHERE department_code = ?", Long.class, code);
    }

    private void visit(String institution, Long patientNo, Long receiver, Long department, java.time.LocalDateTime at, String status,
                       Long doctor, String treatmentStatus, Integer waitMinutes, Integer treatmentMinutes) {
        jdbc.update("INSERT INTO check_in (patient_no, user_id, department_id, check_in_date, check_in_status, intt_cd) VALUES (?, ?, ?, ?, ?, ?)",
                patientNo, receiver, department, at, status, institution);
        if (treatmentStatus == null) {
            return;
        }
        java.time.LocalDateTime start = at.plusMinutes(waitMinutes);
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, "
                + "treatment_start_time, treatment_end_time, intt_cd) SELECT MAX(check_in_id), ?, ?, 'OUTPATIENT', ?, ?, ?, ?, ? FROM check_in",
                patientNo, doctor, treatmentStatus, at, start, treatmentMinutes == null ? null : start.plusMinutes(treatmentMinutes), institution);
    }

    private static String counts(JsonNode row) {
        List<String> values = new ArrayList<>();
        for (String field : List.of("label", "received", "completed", "unfinished", "cancelled", "completionRate", "waitMinutes", "treatmentMinutes")) {
            values.add(row.path(field).asText());
        }
        return String.join(" ", values);
    }

    private static List<String> types(JsonNode body) {
        List<String> types = new ArrayList<>();
        body.path("types").forEach(type -> types.add(type.path("name").asText() + " " + type.path("total").asInt()));
        return types;
    }

    private List<String> readTargets(String entity, Long userId) {
        return jdbc.queryForList("SELECT entity_id FROM audit_log WHERE action_type = 'READ' AND entity_type = ? AND user_id = ? ORDER BY id",
                String.class, entity, userId);
    }

    private static List<List<String>> rowsUnder(String heading, List<List<String>> rows) {
        List<String> firstCells = rows.stream().map(row -> row.isEmpty() ? "" : row.get(0)).toList();
        assertThat(firstCells).contains(heading);
        return rows.subList(firstCells.indexOf(heading) + 1, rows.size());
    }

    private List<List<String>> sheetRows(String path, String token) throws Exception {
        HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        DataFormatter formatter = new DataFormatter();
        List<List<String>> rows = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(response.body()))) {
            Sheet sheet = workbook.getSheetAt(0);
            CellRangeAddress repeated = sheet.getRepeatingRows();
            for (int i = repeated == null ? 0 : repeated.getLastRow() + 1; i <= sheet.getLastRowNum(); i++) {
                List<String> cells = new ArrayList<>();
                sheet.getRow(i).forEach(cell -> cells.add(formatter.formatCellValue(cell)));
                rows.add(cells);
            }
        }
        return rows;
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
            assertThat(put("/api/examination/" + kind[0] + "/" + id, doctor, "{}").statusCode()).as("취소 전에는 수정됨 " + kind[0]).isEqualTo(200);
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
        int ownUpdated = put("/api/contract/relay/" + own, adminOf(HOME), "{\"isActive\":false}").statusCode();
        int ownActivated = post("/api/contract/relay/" + own + "/activate", adminOf(HOME), "").statusCode();

        // then
        assertThat(List.of(activated, updated)).containsOnly(404);
        assertThat(List.of(ownUpdated, ownActivated)).allMatch(status -> status < 300);
        assertThat(jdbc.queryForObject("SELECT is_active FROM contract_relay WHERE contract_relay_id = ?", Boolean.class, unassigned)).isFalse();
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mappings;

    private static final Map<String, String> MENU_LISTS = Map.of(
            "PAYMENT", "/api/payment", "PAYMENT_RECOVERY", "/api/payment/recovery",
            "CERTIFICATE_FEE", "/api/certificate-fees/refund-pending", "PARKING_PASS", "/api/parking-passes",
            "SURVEY", "/api/surveys");
    private static final Map<String, List<String>> MENU_WORKS = Map.of(
            "PAYMENT", List.of("PAYMENT_VIEW", "PAYMENT_REGISTER", "CASH_COLLECT", "PAYMENT_COMPLETE", "PAYMENT_CANCEL", "PAYMENT_REFUND"),
            "PAYMENT_RECOVERY", List.of("PAYMENT_RECOVERY_VIEW", "PAYMENT_RECOVERY_RETRY"),
            "CERTIFICATE_FEE", List.of("FEE_VIEW", "FEE_BILL", "CASH_COLLECT", "FEE_CANCEL", "FEE_WAIVE", "FEE_REFUND"),
            "PARKING_PASS", List.of("PARKING_VIEW", "PARKING_ISSUE", "PARKING_USE", "PARKING_CANCEL", "PARKING_CORRECT",
                    "VEHICLE_NUMBER_VIEW"),
            "SURVEY", List.of("SURVEY_VIEW", "SURVEY_MANAGE"));

    private Long staffOf(String loginId, String role, String institution) {
        Long id = user(loginId, role, institution);
        membership(id, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, institution));
        return id;
    }

    private static String quoted(List<String> values) {
        return values.isEmpty() ? "" : "\"" + String.join("\",\"", values) + "\"";
    }

    private int menu(String token, Long target, String menu, List<String> before, List<String> after) throws Exception {
        return menu(token, target, menu, before, after, null);
    }

    private int menu(String token, Long target, String menu, List<String> before, List<String> after,
                     List<String> affected) throws Exception {
        return put("/api/finance-permissions/menus/" + menu + "/users/" + target, token,
                "{\"before\":[" + quoted(before) + "],\"after\":[" + quoted(after) + "]," + affectedPart(affected)
                        + "\"reason\":\"창구 지원\"}").statusCode();
    }

    private HttpResponse<String> revoke(String token, Long grant, List<String> affected) throws Exception {
        return post("/api/finance-permissions/" + grant + "/revoke", token, "{" + affectedPart(affected) + "\"reason\":\"업무 조정\"}");
    }

    private static String affectedPart(List<String> affected) {
        return affected == null ? "" : "\"affectedMenus\":[" + quoted(affected) + "],";
    }

    private List<String> activePermissions(Long userId) {
        return jdbc.queryForList("SELECT permission FROM finance_permission_grant WHERE user_id = ? AND active_marker = 1 "
                + "ORDER BY permission", String.class, userId);
    }

    @Test
    @DisplayName("메뉴를 추가받은 간호사는 받은 업무만 쓸 수 있고 회수하면 같은 로그인으로도 바로 막힌다")
    void menuGrantOpensOnlyChosenWorkAndRevokeClosesSameLogin() throws Exception {
        // given
        Long nurse = staffOf("menu-nurse", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        String cancel = "{\"cancelReason\":\"착오 등록\"}";
        String refund = "{\"refundAmount\":1000,\"refundMethod\":\"CASH\",\"refundReason\":\"착오 수납\"}";
        List<Integer> before = new ArrayList<>();
        for (String path : MENU_LISTS.values()) {
            before.add(get(path, token).statusCode());
        }

        // when
        int granted = menu(adminOf(HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW", "PAYMENT_CANCEL"));
        int list = get("/api/payment", token).statusCode();
        int cancelled = post("/api/payment/999999/cancel", token, cancel).statusCode();
        int refunded = post("/api/payment/999999/refund", token, refund).statusCode();
        int registered = post("/api/payment/register", token, "{\"treatmentId\":1,\"paymentMethod\":\"CASH\"}").statusCode();
        int statistics = get("/api/payment/statistics/unpaid", token).statusCode();
        int fees = get("/api/certificate-fees/refund-pending", token).statusCode();
        int changed = menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW", "PAYMENT_CANCEL"), List.of("PAYMENT_VIEW"));
        int cancelledLater = post("/api/payment/999999/cancel", token, cancel).statusCode();
        int listLater = get("/api/payment", token).statusCode();
        int revoked = menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW"), List.of());
        int listClosed = get("/api/payment", token).statusCode();

        // then
        assertThat(before).containsOnly(403);
        assertThat(List.of(granted, changed, revoked)).containsOnly(204);
        assertThat(List.of(list, listLater)).containsOnly(200);
        assertThat(cancelled).isNotIn(401, 403, 500);
        assertThat(List.of(refunded, registered, statistics, fees, cancelledLater, listClosed)).containsOnly(403);
        assertThat(activePermissions(nurse)).isEmpty();
    }

    @Test
    @DisplayName("추가할 수 있는 메뉴를 모두 받아도 진료와 처방과 동의서와 직원 관리는 열리지 않고 회수하면 모두 닫힌다")
    void everyMenuStillExcludesMedicalWork() throws Exception {
        // given
        Long clerk = staffOf("menu-records", "MEDICAL_RECORDS", HOME);
        String token = token(clerk, "MEDICAL_RECORDS", HOME);

        // when
        List<Integer> saved = new ArrayList<>();
        List<Integer> opened = new ArrayList<>();
        for (String menu : MENU_LISTS.keySet()) {
            List<String> held = MENU_WORKS.get(menu).stream().filter(activePermissions(clerk)::contains).toList();
            saved.add(menu(adminOf(HOME), clerk, menu, held, MENU_WORKS.get(menu)));
            opened.add(get(MENU_LISTS.get(menu), token).statusCode());
        }
        int treatment = post("/api/treatment", token, "{\"checkInId\":1,\"patientNo\":" + homePatientA + ",\"treatmentDoc\":" + homeDoctor + "}").statusCode();
        int prescription = post("/api/prescription/register", token, "{}").statusCode();
        int assignment = get("/api/check-in/assignments", token).statusCode();
        int users = get("/api/users", token).statusCode();
        int consent = post("/api/consents", token, "{\"patientNo\":" + homePatientA + ",\"treatmentId\":1,\"templateCode\":\"SURGERY\"}").statusCode();
        List<Integer> removed = new ArrayList<>();
        List<Integer> closed = new ArrayList<>();
        for (String menu : MENU_LISTS.keySet()) {
            List<String> held = MENU_WORKS.get(menu).stream().filter(activePermissions(clerk)::contains).toList();
            List<String> confirmed = held.contains("CASH_COLLECT") ? List.of(menu) : null;
            removed.add(menu(adminOf(HOME), clerk, menu, held, List.of(), confirmed));
            closed.add(get(MENU_LISTS.get(menu), token).statusCode());
        }

        // then
        assertThat(saved).containsOnly(204);
        assertThat(opened).containsOnly(200);
        assertThat(List.of(treatment, prescription, assignment, users, consent)).containsOnly(403);
        assertThat(removed).containsOnly(204);
        assertThat(closed).containsOnly(403);
        assertThat(activePermissions(clerk)).isEmpty();
    }

    @Test
    @DisplayName("추가 권한으로 열리는 주소는 수납과 수수료와 주차와 설문뿐이고 설문이 아니면 조회 권한을 항상 함께 요구한다")
    void delegatedPermissionsAppearOnlyOnDeskWork() {
        // given
        List<String> allowed = List.of("PaymentController", "PaymentRecoveryController", "CertificateFeeController",
                "ParkingPassController", "SurveyController");
        List<String> views = List.of("PAYMENT_VIEW", "PAYMENT_RECOVERY_VIEW", "FEE_VIEW", "PARKING_VIEW");
        Map<Boolean, List<org.springframework.web.method.HandlerMethod>> delegated = new java.util.HashMap<>(
                Map.of(true, new ArrayList<>(), false, new ArrayList<>()));

        // when
        mappings.getHandlerMethods().forEach((mapping, method) -> {
            var rule = method.getMethodAnnotation(com.sleekydz86.core.common.annotation.AuthRole.class);
            if (rule != null && rule.permissions().length + rule.anyPermissions().length > 0) {
                delegated.get(mapping.getMethodsCondition().getMethods()
                        .contains(org.springframework.web.bind.annotation.RequestMethod.GET)).add(method);
            }
        });

        // then
        assertThat(delegated.get(true).size() + delegated.get(false).size()).isEqualTo(45);
        assertThat(delegated.get(false)).isNotEmpty();
        delegated.forEach((read, methods) -> assertThat(methods).allSatisfy(method -> {
            var rule = method.getMethodAnnotation(com.sleekydz86.core.common.annotation.AuthRole.class);
            assertThat(allowed).contains(method.getBeanType().getSimpleName());
            if (method.getBeanType().getSimpleName().equals("SurveyController")) {
                assertThat(rule.permissions()).containsExactly(read ? new String[0] : new String[]{"SURVEY_MANAGE"});
                assertThat(rule.anyPermissions()).containsExactly(read ? new String[]{"SURVEY_VIEW", "SURVEY_MANAGE"} : new String[0]);
                return;
            }
            assertThat(rule.anyPermissions()).isEmpty();
            assertThat(views).contains(rule.permissions()[0]);
            if (!read) {
                assertThat(rule.permissions()).hasSize(2);
            }
            assertThat(rule.permissions()).allSatisfy(name -> assertThat(
                    com.sleekydz86.finance.permission.grant.FinancePermission.valueOf(name)).isNotNull());
        }));
    }

    @Test
    @DisplayName("원무 직원은 추가 권한 없이도 하던 업무를 그대로 하고 간호사는 수납 세부 권한만으로는 들어가지 못하며 설문 관리만으로는 설문을 본다")
    void staffKeepsDutiesAndActionAloneIsNotEnough() throws Exception {
        // given
        Long nurse = staffOf("menu-action-only", "NURSE", HOME);
        grantPermission(nurse, HOME, "PAYMENT_CANCEL");
        grantPermission(nurse, HOME, "SURVEY_MANAGE");
        String staff = token(homeStaff, "STAFF", HOME);
        String token = token(nurse, "NURSE", HOME);

        // when
        List<Integer> duties = new ArrayList<>();
        for (String menu : List.of("PAYMENT", "PAYMENT_RECOVERY", "CERTIFICATE_FEE", "PARKING_PASS")) {
            duties.add(get(MENU_LISTS.get(menu), staff).statusCode());
        }
        int staffSurvey = get("/api/surveys", staff).statusCode();
        int cancel = post("/api/payment/999999/cancel", token, "{\"cancelReason\":\"착오 등록\"}").statusCode();
        int survey = get("/api/surveys", token).statusCode();

        // then
        assertThat(duties).containsOnly(200);
        assertThat(List.of(staffSurvey, cancel)).containsOnly(403);
        assertThat(survey).isEqualTo(200);
    }

    @Test
    @DisplayName("설문 조회만 받은 직원은 목록을 보고 등록은 못 하며 설문 관리를 함께 받으면 등록할 수 있다")
    void surveyViewDoesNotAllowWriting() throws Exception {
        // given
        Long nurse = staffOf("menu-survey", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        String today = java.time.LocalDate.now().toString();
        String body = "{\"title\":\"만족도 조사\",\"description\":\"\",\"surveyType\":\"STAFF\",\"startDate\":\"" + today
                + "\",\"endDate\":\"" + today + "\"}";
        menu(adminOf(HOME), nurse, "SURVEY", List.of(), List.of("SURVEY_VIEW"));

        // when
        int list = get("/api/surveys", token).statusCode();
        int refused = post("/api/surveys", token, body).statusCode();
        menu(adminOf(HOME), nurse, "SURVEY", List.of("SURVEY_VIEW"), List.of("SURVEY_VIEW", "SURVEY_MANAGE"));
        int allowed = post("/api/surveys", token, body).statusCode();

        // then
        assertThat(list).isEqualTo(200);
        assertThat(refused).isEqualTo(403);
        assertThat(allowed).isNotIn(401, 403, 500);
    }

    @Test
    @DisplayName("다른 병원 직원과 자기 자신과 원무 직원과 묶음에 없는 권한과 조회 없는 부여는 모두 거절한다")
    void menuRejectsWrongTargetsAndSelections() throws Exception {
        // given
        Long nurse = staffOf("menu-target", "NURSE", HOME);
        Long outsider = staffOf("menu-outsider", "NURSE", OTHER);
        grantPermission(homeDoctor, HOME, "PERMISSION_MANAGE");
        String manager = token(homeDoctor, "DOCTOR", HOME);
        List<String> view = List.of("PAYMENT_VIEW");

        // when
        int otherHospital = menu(adminOf(HOME), outsider, "PAYMENT", List.of(), view);
        int staffTarget = menu(adminOf(HOME), homeStaff, "PAYMENT", List.of(), view);
        int adminSelf = menu(adminOf(HOME), admin, "PAYMENT", List.of(), view);
        int managerSelf = menu(manager, homeDoctor, "PAYMENT", List.of(), view);
        int notHeld = menu(manager, nurse, "PAYMENT", List.of(), view);
        int noManage = menu(token(homeStaff, "STAFF", HOME), nurse, "PAYMENT", List.of(), view);
        int unknownMenu = menu(adminOf(HOME), nurse, "TREATMENT", List.of(), view);
        int foreignPermission = menu(adminOf(HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW", "STAFF_MANAGE"));
        int withoutView = menu(adminOf(HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_CANCEL"));
        int stale = menu(adminOf(HOME), nurse, "PAYMENT", view, List.of("PAYMENT_VIEW", "PAYMENT_CANCEL"));

        // then
        assertThat(List.of(otherHospital, unknownMenu)).containsOnly(404);
        assertThat(List.of(adminSelf, managerSelf, notHeld, noManage)).containsOnly(403);
        assertThat(List.of(staffTarget, foreignPermission, withoutView)).containsOnly(400);
        assertThat(stale).isEqualTo(409);
        assertThat(activePermissions(nurse)).isEmpty();
        assertThat(activePermissions(outsider)).isEmpty();
        assertThat(activePermissions(admin)).isEmpty();
        assertThat(activePermissions(homeDoctor)).containsExactly("PERMISSION_MANAGE");
    }

    @Test
    @DisplayName("원무 권한 관리자는 원무 기본 업무와 자기가 가진 권한만 다른 직군에 줄 수 있다")
    void staffManagerDelegatesOnlyWhatTheyHave() throws Exception {
        // given
        Long nurse = staffOf("menu-delegate", "NURSE", HOME);
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        grantPermission(homeStaff, HOME, "PAYMENT_CANCEL");
        String manager = token(homeStaff, "STAFF", HOME);

        // when
        int beyond = menu(manager, nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW", "PAYMENT_REFUND"));
        List<String> afterBeyond = activePermissions(nurse);
        int within = menu(manager, nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW", "PAYMENT_CANCEL"));
        JsonNode menus = json.readTree(get("/api/finance-permissions/menus", manager).body()).get("menus");
        List<String> grantable = new ArrayList<>();
        menus.forEach(menu -> menu.get("grantable").forEach(name -> grantable.add(name.asText())));

        // then
        assertThat(beyond).isEqualTo(403);
        assertThat(afterBeyond).isEmpty();
        assertThat(within).isEqualTo(204);
        assertThat(grantable).containsExactlyInAnyOrder("PAYMENT_VIEW", "PAYMENT_REGISTER", "PAYMENT_CANCEL",
                "PAYMENT_RECOVERY_VIEW", "PAYMENT_RECOVERY_RETRY", "FEE_VIEW", "FEE_BILL", "PARKING_VIEW");
    }

    @Test
    @DisplayName("쓰지 못하던 환불 권한이 남은 직원에게 그 권한이 없는 관리자가 조회를 더해 환불을 살릴 수 없다")
    void dormantPermissionCannotBeOpenedByManagerWithoutIt() throws Exception {
        // given
        Long nurse = staffOf("menu-dormant", "NURSE", HOME);
        grantPermission(nurse, HOME, "PAYMENT_REFUND");
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        List<String> held = List.of("PAYMENT_REFUND");
        List<String> opened = List.of("PAYMENT_VIEW", "PAYMENT_REFUND");

        // when
        int byMenu = menu(manager, nurse, "PAYMENT", held, opened);
        int byForm = post("/api/finance-permissions", manager,
                "{\"userId\":" + nurse + ",\"permission\":\"PAYMENT_VIEW\",\"reason\":\"창구 지원\"}").statusCode();
        List<String> after = activePermissions(nurse);
        int byAdmin = menu(adminOf(HOME), nurse, "PAYMENT", held, opened);

        // then
        assertThat(List.of(byMenu, byForm)).containsOnly(403);
        assertThat(after).containsExactly("PAYMENT_REFUND");
        assertThat(byAdmin).isEqualTo(204);
    }

    @Test
    @DisplayName("수수료와 주차는 조회만 받으면 업무마다 서버가 막는다")
    void feeAndParkingActionsNeedTheirOwnPermission() throws Exception {
        // given
        Long nurse = staffOf("menu-view-only", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        List<Integer> granted = List.of(
                menu(adminOf(HOME), nurse, "CERTIFICATE_FEE", List.of(), List.of("FEE_VIEW")),
                menu(adminOf(HOME), nurse, "PARKING_PASS", List.of(), List.of("PARKING_VIEW")),
                menu(adminOf(HOME), nurse, "PAYMENT_RECOVERY", List.of(), List.of("PAYMENT_RECOVERY_VIEW")));
        List<Integer> lists = new ArrayList<>();
        for (String menu : List.of("CERTIFICATE_FEE", "PARKING_PASS", "PAYMENT_RECOVERY")) {
            lists.add(get(MENU_LISTS.get(menu), token).statusCode());
        }

        // when
        List<Integer> statuses = new ArrayList<>();
        for (String path : List.of("/api/certificate-fees", "/api/certificate-fees/1/pay", "/api/certificate-fees/1/cancel",
                "/api/certificate-fees/1/waive", "/api/certificate-fees/1/refund", "/api/parking-passes",
                "/api/parking-passes/1/use", "/api/parking-passes/1/cancel", "/api/parking-passes/1/vehicle-correction",
                "/api/parking-passes/1/vehicle-view", "/api/payment/recovery/1/retry")) {
            statuses.add(post(path, token, "{}").statusCode());
        }

        // then
        assertThat(granted).containsOnly(204);
        assertThat(lists).containsOnly(200);
        assertThat(statuses).hasSize(11).containsOnly(403);
    }

    @Test
    @DisplayName("업무 권한까지 받은 간호사는 수수료 청구와 수납과 취소와 면제와 환불 그리고 주차 발급부터 사용까지 실제로 처리한다")
    void grantedNurseFinishesFeeAndParkingWork() throws Exception {
        // given
        Long nurse = staffOf("menu-all-work", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        for (String permission : List.of("FEE_VIEW", "FEE_BILL", "CASH_COLLECT", "FEE_CANCEL", "FEE_WAIVE", "FEE_REFUND", "PARKING_VIEW",
                "PARKING_ISSUE", "PARKING_USE", "PARKING_CANCEL", "PARKING_CORRECT", "VEHICLE_NUMBER_VIEW")) {
            grantPermission(nurse, HOME, permission);
        }
        jdbc.update("INSERT INTO kcd_code (active, code, name_korean) VALUES (1, 'J00', '급성 비인두염')");
        Map<String, Integer> statuses = new LinkedHashMap<>();

        // when
        try {
            JsonNode paid = step(statuses, "수납", "/api/certificate-fees/%d/pay", step(statuses, "청구", "/api/certificate-fees", null,
                    "{\"certificateId\":" + certificate(1, homePatientA) + "}", token), FEE_PAY, token);
            JsonNode pass = step(statuses, "주차 발급", "/api/parking-passes", null,
                    "{\"certificateId\":" + paid.path("certificateId").asLong() + ",\"vehicleNo\":\"12가3456\"}", token);
            step(statuses, "차량 번호 조회", "/api/parking-passes/%d/vehicle-view", pass, "{\"reason\":\"차량 확인\"}", token);
            JsonNode corrected = step(statuses, "차량 번호 정정", "/api/parking-passes/%d/vehicle-correction", pass,
                    "{\"version\":VERSION,\"vehicleNo\":\"34나5678\",\"reason\":\"번호 오기\"}", token);
            step(statuses, "주차 사용", "/api/parking-passes/%d/use", corrected, "{\"version\":VERSION}", token);
            String close = "{\"version\":VERSION,\"reason\":\"잘못 청구\"}";
            step(statuses, "청구 취소", "/api/certificate-fees/%d/cancel", step(statuses, "청구", "/api/certificate-fees", null,
                    "{\"certificateId\":" + certificate(2, homePatientA) + "}", token), close, token);
            step(statuses, "면제", "/api/certificate-fees/%d/waive", step(statuses, "청구", "/api/certificate-fees", null,
                    "{\"certificateId\":" + certificate(3, homePatientA) + "}", token), close, token);
            JsonNode returned = step(statuses, "수납", "/api/certificate-fees/%d/pay", step(statuses, "청구", "/api/certificate-fees", null,
                    "{\"certificateId\":" + certificate(4, homePatientB) + "}", token), FEE_PAY, token);
            JsonNode second = step(statuses, "주차 발급", "/api/parking-passes", null,
                    "{\"certificateId\":" + returned.path("certificateId").asLong() + ",\"vehicleNo\":\"56다7890\"}", token);
            step(statuses, "주차 취소", "/api/parking-passes/%d/cancel", second, close, token);
            step(statuses, "환불", "/api/certificate-fees/%d/refund", returned, close, token);
        } finally {
            for (String table : List.of("parking_exemption_pass", "certificate_fee", "diagnosis_certificate", "kcd_code")) {
                jdbc.update("DELETE FROM " + table);
            }
        }

        // then
        assertThat(statuses).containsOnly(Map.entry("청구", 201), Map.entry("수납", 200), Map.entry("주차 발급", 201), Map.entry("차량 번호 조회", 200),
                Map.entry("차량 번호 정정", 200), Map.entry("주차 사용", 200), Map.entry("청구 취소", 200), Map.entry("면제", 200),
                Map.entry("주차 취소", 200), Map.entry("환불", 200));
    }

    private JsonNode step(Map<String, Integer> statuses, String name, String path, JsonNode target, String body, String token) throws Exception {
        long id = target == null ? 0 : target.path(target.has("passId") ? "passId" : "feeId").asLong();
        HttpResponse<String> response = post(path.formatted(id), token,
                target == null ? body : body.replace("VERSION", target.path("version").asText()).replaceAll("\"version\":\\d+", "\"version\":" + target.path("version").asText())
                        .replaceAll("\"paidAmount\":\\d+", "\"paidAmount\":" + target.path("billedAmount").asText()));
        statuses.merge(name, response.statusCode(), Math::max);
        return json.readTree(response.body());
    }

    private Long certificate(int number, Long patientNo) {
        jdbc.update("INSERT INTO diagnosis_certificate (intt_cd, certificate_number, diagnosis_date, diagnosis_name, issued_at, status, doctor_id, kcd_code_id, patient_id) "
                + "SELECT ?, ?, CURDATE(), '급성 비인두염', NOW(6), 'ISSUED', ?, MAX(id), ? FROM kcd_code", HOME, "DC-20270102-000" + number, homeDoctor, patientNo);
        return jdbc.queryForObject("SELECT MAX(certificate_id) FROM diagnosis_certificate", Long.class);
    }

    @Test
    @DisplayName("설문 관리 권한을 가진 권한 관리자는 설문 조회를 따로 받지 않아도 설문 메뉴를 줄 수 있다")
    void surveyManagerCanDelegateSurveyMenu() throws Exception {
        // given
        Long nurse = staffOf("menu-survey-delegate", "NURSE", HOME);
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        List<String> view = List.of("SURVEY_VIEW");

        // when
        int without = menu(manager, nurse, "SURVEY", List.of(), view);
        grantPermission(homeStaff, HOME, "SURVEY_MANAGE");
        int with = menu(manager, nurse, "SURVEY", List.of(), view);

        // then
        assertThat(without).isEqualTo(403);
        assertThat(with).isEqualTo(204);
        assertThat(activePermissions(nurse)).containsExactly("SURVEY_VIEW");
    }

    private void legacySurveyGrant(Long userId, String institution) {
        jdbc.update("INSERT INTO survey_manager_grant (intt_cd, user_id, active_marker, granted_by, reason, granted_at) "
                + "VALUES (?, ?, 1, ?, '설문 담당', NOW(6))", institution, userId, admin);
    }

    private static String surveyBody() {
        String today = java.time.LocalDate.now().toString();
        return "{\"title\":\"외래 만족도\",\"description\":\"\",\"surveyType\":\"STAFF\",\"startDate\":\"" + today
                + "\",\"endDate\":\"" + today + "\"}";
    }

    @Test
    @DisplayName("예전 표에 부여가 남아 있어도 업무 권한 표에서 회수한 직원은 설문을 조회하거나 등록할 수 없다")
    void surveyRevokedInBusinessTableStaysClosedDespiteLegacyGrant() throws Exception {
        // given
        legacySurveyGrant(homeStaff, HOME);
        grantPermission(homeStaff, HOME, "SURVEY_MANAGE");
        String token = token(homeStaff, "STAFF", HOME);
        int listBefore = get("/api/surveys", token).statusCode();

        // when
        int revoked = post("/api/finance-permissions/" + grantId(homeStaff, "SURVEY_MANAGE") + "/revoke", adminOf(HOME),
                "{\"reason\":\"업무 조정\"}").statusCode();
        int list = get("/api/surveys", token).statusCode();
        int create = post("/api/surveys", token, surveyBody()).statusCode();

        // then
        assertThat(listBefore).isEqualTo(200);
        assertThat(revoked).isLessThan(300);
        assertThat(List.of(list, create)).as("회수 뒤 조회와 등록").containsOnly(403);
    }

    @Test
    @DisplayName("원무 직원은 설문 조회만으로는 목록도 등록도 못 하고 설문 조회를 새로 줄 수도 없다")
    void staffNeedsSurveyManageEvenToRead() throws Exception {
        // given
        grantPermission(homeStaff, HOME, "SURVEY_VIEW");
        String token = token(homeStaff, "STAFF", HOME);
        Long clerk = staffOf("survey-clerk", "STAFF", HOME);
        int granted = post("/api/finance-permissions", adminOf(HOME),
                "{\"userId\":" + clerk + ",\"permission\":\"SURVEY_VIEW\",\"reason\":\"업무 분담\"}").statusCode();

        // when
        int list = get("/api/surveys", token).statusCode();
        int create = post("/api/surveys", token, "{\"title\":\"만족도 조사\",\"surveyType\":\"STAFF\"}").statusCode();

        // then
        assertThat(List.of(list, create)).containsOnly(403);
        assertThat(granted).isEqualTo(400);
        assertThat(activePermissions(clerk)).isEmpty();
    }

    private Long legacyGrant(Long userId, String institution, int minutesAgo, boolean audited) {
        jdbc.update("INSERT INTO survey_manager_grant (intt_cd, user_id, active_marker, granted_by, reason, granted_at) "
                + "VALUES (?, ?, 1, ?, '설문 담당', NOW(6) - INTERVAL ? MINUTE)", institution, userId, admin, minutesAgo);
        Long id = jdbc.queryForObject("SELECT MAX(grant_id) FROM survey_manager_grant", Long.class);
        if (audited) {
            surveyAudit("CREATE", "SurveyManagerGrant", id, null, "설문 관리 권한 부여", minutesAgo);
        }
        return id;
    }

    private void surveyAudit(String action, String entity, Long entityId, String before, String after, int minutesAgo) {
        jdbc.update("INSERT INTO audit_log (user_id, action_type, entity_type, entity_id, before_data, after_data, outcome, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'SUCCESS', NOW(6) - INTERVAL ? MINUTE)", admin, action, entity,
                String.valueOf(entityId), before, after, minutesAgo);
    }

    private void moveSurveyGrants() throws Exception {
        try (var connection = dataSource.getConnection()) {
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
                    new org.springframework.core.io.FileSystemResource(MigrationSql.upgrade("move_survey_manager_grant")));
        }
    }

    private Map<String, Integer> surveyVerdicts() {
        Map<String, Integer> verdicts = new java.util.TreeMap<>();
        jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(after_data, '$.decision')), JSON_UNQUOTE(JSON_EXTRACT(after_data, '$.reason')) "
                + "FROM audit_log WHERE entity_type = 'SurveyManagerGrant' AND action_type = 'MIGRATE'",
                (java.sql.ResultSet row) -> {
                    verdicts.merge(row.getString(1) + ":" + row.getString(2), 1, Integer::sum);
                });
        return verdicts;
    }

    private List<Map<String, Object>> surveyGrantRows() {
        return jdbc.queryForList("SELECT * FROM finance_permission_grant WHERE permission = 'SURVEY_MANAGE' ORDER BY grant_id");
    }

    private List<Integer> surveyAccess(Long userId, String role, String institution) throws Exception {
        String token = token(userId, role, institution);
        return List.of(get("/api/surveys", token).statusCode(), post("/api/surveys", token, surveyBody()).statusCode());
    }

    private void revokeRow(Long userId, String permission) {
        jdbc.update("UPDATE finance_permission_grant SET active_marker = NULL, revoked_by = ?, revoked_at = NOW(6) "
                + "WHERE user_id = ? AND permission = ?", admin, userId, permission);
    }

    @Test
    @DisplayName("예전 설문 권한은 분명히 유효한 것만 옮기고 회수와 판정 불가는 옮기지 않으며 다시 실행해도 되살아나지 않는다")
    void surveyMigrationMovesOnlyClearlyValidGrants() throws Exception {
        // given
        Long valid = staffOf("mv-valid", "STAFF", HOME);
        legacyGrant(valid, HOME, 60, true);
        Long validOther = staffOf("mv-valid-other", "STAFF", OTHER);
        legacyGrant(validOther, OTHER, 60, true);
        Long regranted = staffOf("mv-regranted", "STAFF", HOME);
        Long firstGrant = legacyGrant(regranted, HOME, 120, true);
        jdbc.update("UPDATE survey_manager_grant SET active_marker = NULL, revoked_by = ?, revoked_at = NOW(6) - INTERVAL 90 MINUTE "
                + "WHERE grant_id = ?", admin, firstGrant);
        surveyAudit("UPDATE", "SurveyManagerGrant", regranted, null, "설문 관리 권한 회수", 90);
        legacyGrant(regranted, HOME, 60, true);

        Long active = staffOf("mv-active", "STAFF", HOME);
        legacyGrant(active, HOME, 60, true);
        grantPermission(active, HOME, "SURVEY_MANAGE");
        Long revoked = staffOf("mv-revoked", "STAFF", HOME);
        legacyGrant(revoked, HOME, 60, true);
        grantPermission(revoked, HOME, "SURVEY_MANAGE");
        revokeRow(revoked, "SURVEY_MANAGE");
        Long legacyRevoked = staffOf("mv-legacy-revoked", "STAFF", HOME);
        Long closed = legacyGrant(legacyRevoked, HOME, 60, true);
        jdbc.update("UPDATE survey_manager_grant SET active_marker = NULL, revoked_by = ?, revoked_at = NOW(6) WHERE grant_id = ?",
                admin, closed);
        Long auditRevoked = staffOf("mv-audit-revoked", "STAFF", HOME);
        legacyGrant(auditRevoked, HOME, 60, true);
        surveyAudit("UPDATE", "FinancePermissionGrant", 999001L, null, "{\"institution\":\"" + HOME + "\",\"targetUserId\":"
                + auditRevoked + ",\"permission\":\"SURVEY_MANAGE\",\"active\":false,\"reason\":\"업무 조정\"}", 30);
        Long menuRevoked = staffOf("mv-menu-revoked", "STAFF", HOME);
        legacyGrant(menuRevoked, HOME, 60, true);
        surveyAudit("UPDATE", "FinancePermissionMenu", menuRevoked,
                "{\"institution\":\"" + HOME + "\",\"permissions\":[\"SURVEY_VIEW\",\"SURVEY_MANAGE\"]}",
                "{\"institution\":\"" + HOME + "\",\"permissions\":[]}", 30);
        Long opsRevoked = staffOf("mv-ops-revoked", "STAFF", HOME);
        legacyGrant(opsRevoked, HOME, 60, true);
        surveyAudit("UPDATE", "SurveyManagerGrant", opsRevoked, null, "설문 관리 권한 회수", 30);
        Long suspended = staffOf("mv-suspended", "STAFF", HOME);
        legacyGrant(suspended, HOME, 60, true);
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", suspended);
        Long moved = staffOf("mv-moved", "STAFF", OTHER);
        legacyGrant(moved, HOME, 60, true);
        Long rehired = staffOf("mv-rehired", "STAFF", HOME);
        legacyGrant(rehired, HOME, 60, true);
        surveyAudit("RETIRE", "User", rehired, null, "{}", 30);

        Long shared = staffOf("mv-shared", "STAFF", HOME);
        membership(shared, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        legacyGrant(shared, HOME, 60, true);
        legacyGrant(shared, OTHER, 60, true);
        surveyAudit("UPDATE", "SurveyManagerGrant", shared, null, "설문 관리 권한 회수", 30);
        Long doctor = staffOf("mv-doctor", "DOCTOR", HOME);
        legacyGrant(doctor, HOME, 60, true);
        Long conflict = staffOf("mv-conflict", "STAFF", HOME);
        Long broken = legacyGrant(conflict, HOME, 60, true);
        jdbc.update("UPDATE survey_manager_grant SET revoked_at = NOW(6) WHERE grant_id = ?", broken);
        Long newcomer = staffOf("mv-newcomer", "STAFF", HOME);
        legacyGrant(newcomer, HOME, 60, true);
        jdbc.update("UPDATE user_institution SET created_date = NOW(6) WHERE user_id = ?", newcomer);
        Long unaudited = staffOf("mv-unaudited", "STAFF", HOME);
        legacyGrant(unaudited, HOME, 60, false);

        jdbc.update("UPDATE user_institution SET created_date = NOW(6) - INTERVAL 1 DAY WHERE user_id <> ?", newcomer);
        List<Map<String, Object>> legacyBefore = jdbc.queryForList("SELECT * FROM survey_manager_grant ORDER BY grant_id");
        List<Integer> validBefore = surveyAccess(valid, "STAFF", HOME);
        Map<String, Integer> expected = new java.util.TreeMap<>(Map.ofEntries(
                Map.entry("MOVE:VALID", 3), Map.entry("EXCLUDE:ALREADY_ACTIVE", 1),
                Map.entry("EXCLUDE:REVOKED_IN_BUSINESS_TABLE", 1), Map.entry("EXCLUDE:REVOKED_IN_LEGACY_TABLE", 1),
                Map.entry("EXCLUDE:REVOKED_IN_AUDIT", 3), Map.entry("EXCLUDE:ACCOUNT_NOT_USABLE", 1),
                Map.entry("EXCLUDE:NOT_IN_INSTITUTION", 1), Map.entry("EXCLUDE:RETIRED_AFTER_GRANT", 1),
                Map.entry("HOLD:REVOKE_INSTITUTION_UNKNOWN", 2), Map.entry("HOLD:NOT_STAFF_ROLE", 1),
                Map.entry("HOLD:LEGACY_ROW_CONFLICT", 1), Map.entry("HOLD:MEMBERSHIP_NEWER_THAN_GRANT", 1),
                Map.entry("HOLD:GRANT_AUDIT_MISSING", 1)));

        // when
        moveSurveyGrants();
        Map<String, Integer> firstRun = surveyVerdicts();
        List<Map<String, Object>> movedRows = surveyGrantRows();
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE' WHERE id = ?", suspended);
        moveSurveyGrants();
        Map<String, Integer> secondRun = surveyVerdicts();
        List<Map<String, Object>> rerunRows = surveyGrantRows();

        // then
        assertThat(firstRun).isEqualTo(expected);
        assertThat(secondRun).isEqualTo(expected);
        assertThat(rerunRows).isEqualTo(movedRows);
        assertThat(jdbc.queryForList("SELECT * FROM survey_manager_grant ORDER BY grant_id")).isEqualTo(legacyBefore);
        assertThat(jdbc.queryForList("SELECT user_id FROM finance_permission_grant WHERE permission = 'SURVEY_MANAGE' "
                + "AND active_marker = 1", Long.class)).containsExactlyInAnyOrder(valid, validOther, regranted, active);
        assertThat(validBefore).as("옮기기 전에는 예전 표를 읽지 않음").containsOnly(403);
        for (Long open : List.of(valid, regranted, active)) {
            assertThat(surveyAccess(open, "STAFF", HOME)).as("유효한 직원 %s", open).containsExactly(200, 201);
        }
        assertThat(surveyAccess(validOther, "STAFF", OTHER)).containsExactly(200, 201);
        assertThat(surveyAccess(validOther, "STAFF", HOME)).containsOnly(403);
        for (Long blocked : List.of(revoked, legacyRevoked, auditRevoked, menuRevoked, opsRevoked, suspended, moved, rehired,
                shared, conflict, newcomer, unaudited)) {
            assertThat(surveyAccess(blocked, "STAFF", HOME)).as("옮기지 않은 직원 %s", blocked).containsOnly(403);
        }
        assertThat(surveyAccess(shared, "STAFF", OTHER)).containsOnly(403);
        assertThat(surveyAccess(doctor, "DOCTOR", HOME)).containsOnly(403);

        // when
        int closedNow = post("/api/finance-permissions/" + grantId(valid, "SURVEY_MANAGE") + "/revoke", adminOf(HOME),
                "{\"reason\":\"업무 조정\"}").statusCode();
        moveSurveyGrants();
        jdbc.update("DELETE FROM audit_log WHERE entity_type = 'SurveyManagerGrant' AND action_type = 'MIGRATE'");
        moveSurveyGrants();

        // then
        assertThat(closedNow).isLessThan(300);
        assertThat(activePermissions(valid)).isEmpty();
        assertThat(surveyAccess(valid, "STAFF", HOME)).as("옮긴 뒤 회수하고 다시 실행").containsOnly(403);
        assertThat(surveyVerdicts()).as("판정 기록이 없어져도 회수로 판정").containsEntry("EXCLUDE:REVOKED_IN_BUSINESS_TABLE", 2);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "예전 표 {0} 나머지 {1}")
    @org.junit.jupiter.params.provider.CsvSource({"utf8mb4_0900_ai_ci,utf8mb4_unicode_ci", "utf8mb4_unicode_ci,utf8mb4_0900_ai_ci"})
    @DisplayName("표마다 문자 비교 규칙이 달라도 이관이 멈추지 않고 회수한 권한은 그대로 막는다")
    void surveyMigrationWorksWithMixedCollations(String legacy, String others) throws Exception {
        // given
        Map<String, String> original = new LinkedHashMap<>();
        for (String table : List.of("survey_manager_grant", "finance_permission_grant", "audit_log", "institution")) {
            original.put(table, jdbc.queryForObject("SELECT table_collation FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = ?", String.class, table));
        }
        Long valid = staffOf("mc-valid", "STAFF", HOME);
        Long revoked = staffOf("mc-revoked", "STAFF", HOME);
        jdbc.update("UPDATE user_institution SET created_date = NOW(6) - INTERVAL 1 DAY");
        legacyGrant(valid, HOME, 60, true);
        legacyGrant(revoked, HOME, 60, true);
        grantPermission(revoked, HOME, "SURVEY_MANAGE");
        revokeRow(revoked, "SURVEY_MANAGE");

        // when
        try {
            for (String table : original.keySet()) {
                jdbc.execute("ALTER TABLE " + table + " CONVERT TO CHARACTER SET utf8mb4 COLLATE "
                        + (table.equals("survey_manager_grant") ? legacy : others));
            }
            moveSurveyGrants();
            moveSurveyGrants();
        } finally {
            for (var table : original.entrySet()) {
                jdbc.execute("ALTER TABLE " + table.getKey() + " CONVERT TO CHARACTER SET utf8mb4 COLLATE " + table.getValue());
            }
        }

        // then
        assertThat(surveyVerdicts()).isEqualTo(Map.of("MOVE:VALID", 1, "EXCLUDE:REVOKED_IN_BUSINESS_TABLE", 1));
        assertThat(activePermissions(valid)).containsExactly("SURVEY_MANAGE");
        assertThat(activePermissions(revoked)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"FinancePermissionGrant", "FinancePermissionMenu"})
    @DisplayName("한 병원에서 회수한 감사가 있으면 그 병원만 빼고 다른 병원의 유효한 권한은 옮긴다")
    void surveyMigrationSeparatesInstitutions(String entity) throws Exception {
        // given
        Long shared = staffOf("mi-shared", "STAFF", HOME);
        membership(shared, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        jdbc.update("UPDATE user_institution SET created_date = NOW(6) - INTERVAL 1 DAY");
        legacyGrant(shared, HOME, 60, true);
        legacyGrant(shared, OTHER, 60, true);
        String head = "{\"institution\":\"" + HOME + "\",\"targetUserId\":" + shared;
        if (entity.equals("FinancePermissionMenu")) {
            surveyAudit("UPDATE", entity, shared, head + ",\"permissions\":[\"SURVEY_MANAGE\"]}", head + ",\"permissions\":[]}", 30);
        } else {
            surveyAudit("UPDATE", entity, 999003L, null, head + ",\"permission\":\"SURVEY_MANAGE\",\"active\":false}", 30);
        }

        // when
        moveSurveyGrants();

        // then
        assertThat(surveyVerdicts()).isEqualTo(Map.of("MOVE:VALID", 1, "EXCLUDE:REVOKED_IN_AUDIT", 1));
        assertThat(jdbc.queryForList("SELECT intt_cd FROM finance_permission_grant WHERE user_id = ? AND active_marker = 1",
                String.class, shared)).containsExactly(OTHER);
        assertThat(surveyAccess(shared, "STAFF", HOME)).containsOnly(403);
        assertThat(surveyAccess(shared, "STAFF", OTHER)).containsExactly(200, 201);
    }

    @Test
    @DisplayName("회수 뒤에 예전 표에 다시 적힌 부여와 소속 시각을 모르는 부여는 옮기지 않고 보류한다")
    void surveyMigrationHoldsLaterLegacyGrantAndUnknownMembershipTime() throws Exception {
        // given
        Long later = staffOf("mh-later", "STAFF", HOME);
        Long undated = staffOf("mh-undated", "STAFF", HOME);
        jdbc.update("UPDATE user_institution SET created_date = NOW(6) - INTERVAL 1 DAY");
        jdbc.update("UPDATE user_institution SET created_date = NULL WHERE user_id = ?", undated);
        grantPermission(later, HOME, "SURVEY_MANAGE");
        revokeRow(later, "SURVEY_MANAGE");
        jdbc.update("UPDATE finance_permission_grant SET granted_at = NOW(6) - INTERVAL 2 HOUR, revoked_at = NOW(6) - INTERVAL 90 MINUTE "
                + "WHERE user_id = ?", later);
        legacyGrant(later, HOME, 60, true);
        legacyGrant(undated, HOME, 60, true);

        // when
        moveSurveyGrants();

        // then
        assertThat(surveyVerdicts()).isEqualTo(Map.of("HOLD:GRANTED_AFTER_REVOKE", 1, "HOLD:MEMBERSHIP_TIME_UNKNOWN", 1));
        assertThat(activePermissions(later)).isEmpty();
        assertThat(activePermissions(undated)).isEmpty();
    }

    @Test
    @DisplayName("대상을 알 수 없는 예전 회수 감사가 있으면 그 전에 받은 권한은 옮기지 않고 보류한다")
    void surveyMigrationHoldsWhenRevokeTargetIsUnknown() throws Exception {
        // given
        Long clerk = staffOf("mv-unknown", "STAFF", HOME);
        jdbc.update("UPDATE user_institution SET created_date = NOW(6) - INTERVAL 1 DAY");
        legacyGrant(clerk, HOME, 60, true);
        surveyAudit("UPDATE", "FinancePermissionGrant", 999002L, "\"권한 부여 상태\"", "\"권한 회수 SURVEY_MANAGE 사유 업무 조정\"", 30);

        // when
        moveSurveyGrants();

        // then
        assertThat(surveyVerdicts()).isEqualTo(Map.of("HOLD:REVOKE_TARGET_UNKNOWN", 1));
        assertThat(activePermissions(clerk)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "함께 가진 권한 [{0}]")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "STAFF_MANAGE", "PERMISSION_MANAGE", "LEAVE_APPROVE"})
    @DisplayName("병원 권한 관리자는 설문 권한을 거둘 수 있고 다른 운영 권한이 있는 직원의 계정은 계속 보호된다")
    void surveyRevokeKeepsOperatorAccountsProtected(String other) throws Exception {
        // given
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        String reason = "{\"reason\":\"업무 조정\"}";
        Long first = staffOf("sv-first", "STAFF", HOME);
        Long second = staffOf("sv-second", "STAFF", HOME);
        for (Long target : List.of(first, second)) {
            grantPermission(target, HOME, "SURVEY_MANAGE");
            if (!other.isEmpty()) {
                grantPermission(target, HOME, other);
            }
        }
        List<Integer> accessBefore = surveyAccess(first, "STAFF", HOME);
        List<Integer> stopBefore = List.of(post("/api/users/" + first + "/deactivate", manager, "").statusCode(),
                post("/api/users/" + second + "/retire", manager, "").statusCode());

        // when
        List<Integer> revoked = new ArrayList<>();
        for (Long target : List.of(first, second)) {
            revoked.add(post("/api/finance-permissions/" + grantId(target, "SURVEY_MANAGE") + "/revoke", manager, reason).statusCode());
        }
        List<Integer> accessAfter = surveyAccess(first, "STAFF", HOME);
        int otherRevoked = other.isEmpty() ? 403
                : post("/api/finance-permissions/" + grantId(first, other) + "/revoke", manager, reason).statusCode();
        List<Integer> stopAfter = List.of(post("/api/users/" + first + "/deactivate", manager, "").statusCode(),
                post("/api/users/" + second + "/retire", manager, "").statusCode());

        // then
        assertThat(accessBefore).containsExactly(200, 201);
        assertThat(stopBefore).containsOnly(403);
        assertThat(revoked).allMatch(status -> status < 300);
        assertThat(accessAfter).containsOnly(403);
        assertThat(otherRevoked).isEqualTo(403);
        List<String> states = List.of(first, second).stream()
                .map(id -> jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, id)).toList();
        if (other.isEmpty()) {
            assertThat(stopAfter).allMatch(status -> status < 300);
            assertThat(states).containsExactly("SUSPENDED", "RETIRED");
        } else {
            assertThat(stopAfter).containsOnly(403);
            assertThat(states).containsOnly("ACTIVE");
            assertThat(activePermissions(first)).containsExactly(other);
        }
    }

    @Test
    @DisplayName("설문 권한 회수는 자기 병원 것만 되고 다른 병원에서 받은 설문 권한은 그대로 남는다")
    void surveyRevokeStaysInsideInstitution() throws Exception {
        // given
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        String reason = "{\"reason\":\"업무 조정\"}";
        Long shared = staffOf("sv-shared", "STAFF", HOME);
        membership(shared, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        grantPermission(shared, HOME, "SURVEY_MANAGE");
        Long homeGrant = grantId(shared, "SURVEY_MANAGE");
        grantPermission(shared, OTHER, "SURVEY_MANAGE");
        Long otherGrant = grantId(shared, "SURVEY_MANAGE");

        // when
        int foreign = post("/api/finance-permissions/" + otherGrant + "/revoke", manager, reason).statusCode();
        int own = post("/api/finance-permissions/" + homeGrant + "/revoke", manager, reason).statusCode();

        // then
        assertThat(foreign).isEqualTo(404);
        assertThat(own).isLessThan(300);
        assertThat(surveyAccess(shared, "STAFF", HOME)).containsOnly(403);
        assertThat(surveyAccess(shared, "STAFF", OTHER)).containsExactly(200, 201);
    }

    @Test
    @DisplayName("권한 관리자는 직원 관리 권한을 함께 가진 간호사의 설문 메뉴만 거둘 수 있고 다른 메뉴는 거둘 수 없다")
    void surveyMenuRevokeIsAllowedOnlyForSurvey() throws Exception {
        // given
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        Long nurse = staffOf("sv-nurse", "NURSE", HOME);
        for (String permission : List.of("SURVEY_VIEW", "SURVEY_MANAGE", "PARKING_VIEW", "STAFF_MANAGE")) {
            grantPermission(nurse, HOME, permission);
        }
        List<Integer> before = surveyAccess(nurse, "NURSE", HOME);

        // when
        int parking = menu(manager, nurse, "PARKING_PASS", List.of("PARKING_VIEW"), List.of());
        int survey = menu(manager, nurse, "SURVEY", List.of("SURVEY_VIEW", "SURVEY_MANAGE"), List.of());
        int stopped = post("/api/users/" + nurse + "/deactivate", manager, "").statusCode();

        // then
        assertThat(before).containsExactly(200, 201);
        assertThat(parking).isEqualTo(403);
        assertThat(survey).isEqualTo(204);
        assertThat(surveyAccess(nurse, "NURSE", HOME)).containsOnly(403);
        assertThat(stopped).isEqualTo(403);
        assertThat(activePermissions(nurse)).containsExactly("PARKING_VIEW", "STAFF_MANAGE");
    }

    private int revokeAudits(Long grantId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'FinancePermissionGrant' "
                + "AND action_type = 'UPDATE' AND entity_id = ?", Integer.class, String.valueOf(grantId));
    }

    @Test
    @DisplayName("권한 관리자는 본인과 동료의 업무 권한 관리를 어떤 요청으로도 없앨 수 없고 시스템 관리자는 마지막까지 회수한 뒤 다시 지정할 수 있다")
    void permissionManagerCannotRemoveManagement() throws Exception {
        // given
        Long peer = staffOf("pm-peer", "NURSE", HOME);
        Long next = staffOf("pm-next", "STAFF", HOME);
        Long nurse = staffOf("pm-nurse", "NURSE", HOME);
        for (Long user : List.of(homeStaff, peer)) {
            grantPermission(user, HOME, "PERMISSION_MANAGE");
        }
        grantPermission(homeStaff, HOME, "STAFF_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        String reason = "{\"reason\":\"업무 조정\"}";
        Long own = grantId(homeStaff, "PERMISSION_MANAGE");
        Long peers = grantId(peer, "PERMISSION_MANAGE");
        List<String> manage = List.of("PERMISSION_MANAGE");

        // when
        int peerRevoke = post("/api/finance-permissions/" + peers + "/revoke", manager, reason).statusCode();
        int ownRevoke = post("/api/finance-permissions/" + own + "/revoke", manager, reason).statusCode();
        int peerBulk = menu(manager, peer, "SURVEY", manage, List.of());
        int ownBulk = menu(manager, homeStaff, "SURVEY", manage, List.of());
        int peerRetire = post("/api/users/" + peer + "/retire", manager, "").statusCode();
        int ownRetire = post("/api/users/" + homeStaff + "/retire", manager, "").statusCode();
        List<String> ownAfter = activePermissions(homeStaff);
        List<String> peerAfter = activePermissions(peer);
        int audits = revokeAudits(own) + revokeAudits(peers);
        List<Integer> byAdmin = List.of(
                post("/api/finance-permissions/" + peers + "/revoke", adminOf(HOME), reason).statusCode(),
                post("/api/finance-permissions/" + own + "/revoke", adminOf(HOME), reason).statusCode());
        int left = jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant WHERE intt_cd = ? "
                + "AND permission = 'PERMISSION_MANAGE' AND active_marker = 1", Integer.class, HOME);
        int former = menu(manager, nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW"));
        int appointed = post("/api/finance-permissions", adminOf(HOME),
                "{\"userId\":" + next + ",\"permission\":\"PERMISSION_MANAGE\",\"reason\":\"담당 지정\"}").statusCode();
        int delegated = menu(token(next, "STAFF", HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW"));

        // then
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertThat(peerRevoke).as("동료 회수").isEqualTo(403),
                () -> assertThat(ownRevoke).as("본인 회수").isEqualTo(403),
                () -> assertThat(List.of(peerBulk, ownBulk)).as("일괄 저장").containsOnly(403),
                () -> assertThat(List.of(peerRetire, ownRetire)).as("퇴직").containsOnly(403),
                () -> assertThat(ownAfter).as("본인 권한").contains("PERMISSION_MANAGE", "STAFF_MANAGE"),
                () -> assertThat(peerAfter).as("동료 권한").containsExactly("PERMISSION_MANAGE"),
                () -> assertThat(audits).as("회수 감사").isZero(),
                () -> assertThat(byAdmin).as("시스템 관리자 회수").containsOnly(204),
                () -> assertThat(left).as("남은 관리자").isZero(),
                () -> assertThat(former).as("이전 관리자의 부여").isEqualTo(403),
                () -> assertThat(appointed).as("다시 지정").isEqualTo(201),
                () -> assertThat(delegated).as("새 관리자의 부여").isEqualTo(204));
    }

    private List<Integer> surveyWork(Long userId, String role, String institution) throws Exception {
        String token = token(userId, role, institution);
        Long survey = jdbc.queryForObject("SELECT MIN(survey_id) FROM survey WHERE intt_cd = ?", Long.class, institution);
        return List.of(get("/api/surveys", token).statusCode(), get("/api/surveys/" + survey, token).statusCode(),
                post("/api/surveys", token, surveyBody()).statusCode(),
                put("/api/surveys/" + survey, token, surveyBody()).statusCode(),
                get("/api/surveys/mine", token).statusCode());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} 에게서 {1} 를 {2} 로 회수")
    @org.junit.jupiter.params.provider.CsvSource({"STAFF,SURVEY_VIEW,개별", "STAFF,SURVEY_MANAGE,개별",
            "NURSE,SURVEY_VIEW,개별", "NURSE,SURVEY_MANAGE,개별", "NURSE,SURVEY_VIEW,일괄", "NURSE,SURVEY_MANAGE,일괄"})
    @DisplayName("설문 조회와 설문 관리는 따로 회수되고 남은 권한의 업무와 설문 참여와 다른 병원 권한은 그대로다")
    void surveyPermissionsAreRevokedSeparately(String role, String revoked, String way) throws Exception {
        // given
        List<String> both = List.of("SURVEY_VIEW", "SURVEY_MANAGE");
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        String manager = token(homeStaff, "STAFF", HOME);
        Long target = staffOf("sp-target", role, HOME);
        membership(target, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        post("/api/surveys", adminOf(HOME), surveyBody());
        post("/api/surveys", adminOf(OTHER), surveyBody());
        for (String permission : both) {
            grantPermission(target, HOME, permission);
        }
        Long grant = grantId(target, revoked);
        for (String permission : both) {
            grantPermission(target, OTHER, permission);
        }
        String kept = revoked.equals("SURVEY_VIEW") ? "SURVEY_MANAGE" : "SURVEY_VIEW";
        List<Integer> before = surveyWork(target, role, HOME);

        // when
        int status = way.equals("개별")
                ? post("/api/finance-permissions/" + grant + "/revoke", manager, "{\"reason\":\"업무 조정\"}").statusCode()
                : menu(manager, target, "SURVEY", both, List.of(kept));
        List<String> left = jdbc.queryForList("SELECT permission FROM finance_permission_grant WHERE user_id = ? "
                + "AND intt_cd = ? AND active_marker = 1", String.class, target, HOME);
        List<Integer> after = surveyWork(target, role, HOME);
        List<String> leftAfterWork = jdbc.queryForList("SELECT permission FROM finance_permission_grant WHERE user_id = ? "
                + "AND intt_cd = ? AND active_marker = 1", String.class, target, HOME);

        // then
        List<Integer> open = List.of(200, 200, 201, 200, 200);
        List<Integer> expected = kept.equals("SURVEY_MANAGE") ? open
                : role.equals("NURSE") ? List.of(200, 200, 403, 403, 200) : List.of(403, 403, 403, 403, 200);
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertThat(before).as("회수 전").isEqualTo(open),
                () -> assertThat(status).as("회수 응답").isEqualTo(204),
                () -> assertThat(left).as("남은 권한").containsExactly(kept),
                () -> assertThat(after).as("목록 상세 등록 수정 참여").isEqualTo(expected),
                () -> assertThat(leftAfterWork).as("업무 뒤 권한").containsExactly(kept),
                () -> assertThat(surveyWork(target, role, OTHER)).as("다른 병원").isEqualTo(open));
    }

    @Test
    @DisplayName("다른 관리자가 먼저 바꾼 설문 권한은 이전 목록으로 저장하거나 회수할 수 없고 최신 목록으로 다시 보내면 원한 것만 바뀐다")
    void staleSurveyMenuIsRefusedThenAppliesOnlyIntent() throws Exception {
        // given
        List<String> view = List.of("SURVEY_VIEW");
        List<String> manage = List.of("SURVEY_MANAGE");
        List<String> both = List.of("SURVEY_VIEW", "SURVEY_MANAGE");
        String first = token(homeStaff, "STAFF", HOME);
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        Long nurse = staffOf("st-nurse", "NURSE", HOME);
        grantPermission(nurse, HOME, "SURVEY_VIEW");
        menu(adminOf(HOME), nurse, "SURVEY", view, both);

        // when
        int stale = menu(first, nurse, "SURVEY", view, List.of());
        List<String> afterStale = activePermissions(nurse);
        int audits = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'FinancePermissionMenu' "
                + "AND user_id = ? AND entity_id = ?", Integer.class, homeStaff, String.valueOf(nurse));
        int saved = menu(first, nurse, "SURVEY", both, manage);
        List<String> afterSaved = activePermissions(nurse);
        int revoked = menu(first, nurse, "SURVEY", manage, List.of());
        List<String> afterRevoked = activePermissions(nurse);

        // then
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertThat(stale).as("이전 목록").isEqualTo(409),
                () -> assertThat(afterStale).containsExactlyInAnyOrderElementsOf(both),
                () -> assertThat(audits).isZero(),
                () -> assertThat(saved).as("조회만 회수").isEqualTo(204),
                () -> assertThat(afterSaved).containsExactlyElementsOf(manage),
                () -> assertThat(revoked).as("메뉴 회수").isEqualTo(204),
                () -> assertThat(afterRevoked).isEmpty());
    }

    @Test
    @DisplayName("설문 관리만 가진 직원에게 설문 조회만 줄 수 있는 관리자가 조회를 더할 수 있다")
    void viewerCanAddSurveyViewBesideManage() throws Exception {
        // given
        Long helper = staffOf("sv-helper", "NURSE", HOME);
        grantPermission(helper, HOME, "PERMISSION_MANAGE");
        grantPermission(helper, HOME, "SURVEY_VIEW");
        String manager = token(helper, "NURSE", HOME);
        Long byMenu = staffOf("sv-by-menu", "NURSE", HOME);
        Long byForm = staffOf("sv-by-form", "NURSE", HOME);
        Long none = staffOf("sv-none", "NURSE", HOME);
        grantPermission(byMenu, HOME, "SURVEY_MANAGE");
        grantPermission(byForm, HOME, "SURVEY_MANAGE");

        // when
        int menu = menu(manager, byMenu, "SURVEY", List.of("SURVEY_MANAGE"), List.of("SURVEY_VIEW", "SURVEY_MANAGE"));
        int form = post("/api/finance-permissions", manager,
                "{\"userId\":" + byForm + ",\"permission\":\"SURVEY_VIEW\",\"reason\":\"업무 분담\"}").statusCode();
        int beyond = menu(manager, none, "SURVEY", List.of(), List.of("SURVEY_MANAGE"));

        // then
        assertThat(List.of(menu, form, beyond)).containsExactly(204, 201, 403);
        assertThat(activePermissions(byMenu)).containsExactlyInAnyOrder("SURVEY_VIEW", "SURVEY_MANAGE");
        assertThat(activePermissions(byForm)).containsExactlyInAnyOrder("SURVEY_VIEW", "SURVEY_MANAGE");
        assertThat(activePermissions(none)).isEmpty();
    }

    @Test
    @DisplayName("함께 쓰는 수납 입력이 남는다고 본 뒤 다른 메뉴가 닫히면 메뉴 회수를 멈추고 다시 확인한 뒤에만 함께 회수한다")
    void menuRevokeStopsWhenSharedPermissionWouldDisappear() throws Exception {
        // given
        Long nurse = staffOf("sh-nurse", "NURSE", HOME);
        for (String permission : List.of("PAYMENT_VIEW", "CASH_COLLECT", "FEE_VIEW")) {
            grantPermission(nurse, HOME, permission);
        }
        String path = "/api/finance-permissions/menus/PAYMENT/users/" + nurse;
        String body = "{\"before\":[\"PAYMENT_VIEW\",\"CASH_COLLECT\"],\"after\":[],\"kept\":[%s],\"affectedMenus\":[\"PAYMENT\"],\"reason\":\"지원 종료\"}";
        post("/api/finance-permissions/" + grantId(nurse, "FEE_VIEW") + "/revoke", adminOf(HOME), "{\"reason\":\"업무 조정\"}");

        // when
        int stale = put(path, adminOf(HOME), body.formatted("\"CASH_COLLECT\"")).statusCode();
        List<String> afterStale = activePermissions(nurse);
        int again = put(path, adminOf(HOME), body.formatted("")).statusCode();

        // then
        assertThat(stale).isEqualTo(409);
        assertThat(afterStale).containsExactlyInAnyOrder("PAYMENT_VIEW", "CASH_COLLECT");
        assertThat(again).isEqualTo(204);
        assertThat(activePermissions(nurse)).isEmpty();
    }

    private static final String FEE_PAY = "{\"version\":0,\"paymentMethod\":\"CASH\",\"paidAmount\":1000}";

    private int userRevokeAudits(Long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'UPDATE' AND ("
                + "(entity_type = 'FinancePermissionMenu' AND entity_id = ?) OR (entity_type = 'FinancePermissionGrant' "
                + "AND entity_id IN (SELECT CAST(grant_id AS CHAR) FROM finance_permission_grant WHERE user_id = ?)))",
                Integer.class, String.valueOf(userId), userId);
    }

    private List<Boolean> collects(String token) throws Exception {
        return List.of(put("/api/payment/999999", token, "{\"paymentAmount\":100,\"paymentMethod\":\"CASH\"}").statusCode() != 403,
                post("/api/certificate-fees/999999/pay", token, FEE_PAY).statusCode() != 403);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} 으로 회수")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"저장", "개별"})
    @DisplayName("함께 쓰는 수납 입력은 영향받는 메뉴를 빠뜨리거나 다르게 보내면 회수되지 않고 정확히 보내면 두 메뉴에서 함께 막힌다")
    void sharedPermissionNeedsConfirmedMenus(String way) throws Exception {
        // given
        Long nurse = staffOf("confirm-nurse", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        for (String permission : List.of("PAYMENT_VIEW", "CASH_COLLECT", "FEE_VIEW")) {
            grantPermission(nurse, HOME, permission);
        }
        Long grant = grantId(nurse, "CASH_COLLECT");
        int audits = userRevokeAudits(nurse);
        List<List<String>> wrong = List.of(List.of(), List.of("PAYMENT"), List.of("PAYMENT", "CERTIFICATE_FEE", "SURVEY"));

        // when
        HttpResponse<String> missing = way.equals("개별") ? revoke(adminOf(HOME), grant, null)
                : put("/api/finance-permissions/menus/PAYMENT/users/" + nurse, adminOf(HOME),
                "{\"before\":[\"PAYMENT_VIEW\",\"CASH_COLLECT\"],\"after\":[\"PAYMENT_VIEW\"],\"reason\":\"업무 조정\"}");
        List<Integer> refused = new ArrayList<>();
        for (List<String> menus : wrong) {
            refused.add(way.equals("개별") ? revoke(adminOf(HOME), grant, menus).statusCode()
                    : menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW", "CASH_COLLECT"), List.of("PAYMENT_VIEW"), menus));
        }
        List<String> untouched = activePermissions(nurse);
        List<Boolean> stillCollects = collects(token);
        int auditsAfterRefusal = userRevokeAudits(nurse);
        List<String> both = List.of("CERTIFICATE_FEE", "PAYMENT");
        int confirmed = way.equals("개별") ? revoke(adminOf(HOME), grant, both).statusCode()
                : menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW", "CASH_COLLECT"), List.of("PAYMENT_VIEW"), both);

        // then
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(json.readTree(missing.body()).get("message").asText()).contains("새로 고친 뒤 다시 확인");
        assertThat(refused).containsOnly(409);
        assertThat(untouched).containsExactly("CASH_COLLECT", "FEE_VIEW", "PAYMENT_VIEW");
        assertThat(stillCollects).containsExactly(true, true);
        assertThat(auditsAfterRefusal).isEqualTo(audits);
        assertThat(confirmed).isEqualTo(204);
        assertThat(activePermissions(nurse)).containsExactly("FEE_VIEW", "PAYMENT_VIEW");
        assertThat(collects(token)).containsExactly(false, false);
        assertThat(userRevokeAudits(nurse)).isEqualTo(audits + 1);
    }

    @Test
    @DisplayName("기존 메뉴 회수 요청은 수납 입력이 남을 때만 통과하고 함께 사라질 때는 거절된다")
    void oldMenuRevokeCannotDropSharedPermission() throws Exception {
        // given
        Long keeps = staffOf("old-keeps", "NURSE", HOME);
        Long loses = staffOf("old-loses", "NURSE", HOME);
        for (Long nurse : List.of(keeps, loses)) {
            grantPermission(nurse, HOME, "PAYMENT_VIEW");
            grantPermission(nurse, HOME, "CASH_COLLECT");
        }
        grantPermission(keeps, HOME, "FEE_VIEW");
        List<String> payment = List.of("PAYMENT_VIEW", "CASH_COLLECT");

        // when
        int kept = menu(adminOf(HOME), keeps, "PAYMENT", payment, List.of());
        int dropped = menu(adminOf(HOME), loses, "PAYMENT", payment, List.of());

        // then
        assertThat(kept).isEqualTo(204);
        assertThat(activePermissions(keeps)).containsExactly("CASH_COLLECT", "FEE_VIEW");
        assertThat(dropped).isEqualTo(400);
        assertThat(activePermissions(loses)).containsExactly("CASH_COLLECT", "PAYMENT_VIEW");
        assertThat(userRevokeAudits(loses)).isZero();
    }

    @Test
    @DisplayName("영향받는 메뉴는 직군과 계정 상태를 따른다 원무는 조회 권한이 없어도 두 메뉴이고 정지된 직원과 메뉴가 닫힌 직원은 빈 목록이다")
    void affectedMenusFollowRoleAndAccount() throws Exception {
        // given
        Long clerk = staffOf("affect-clerk", "STAFF", HOME);
        Long closed = staffOf("affect-closed", "NURSE", HOME);
        Long stopped = staffOf("affect-stopped", "STAFF", HOME);
        for (Long target : List.of(clerk, closed, stopped)) {
            grantPermission(target, HOME, "CASH_COLLECT");
        }
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", stopped);

        // when
        int clerkEmpty = revoke(adminOf(HOME), grantId(clerk, "CASH_COLLECT"), List.of()).statusCode();
        int clerkBoth = revoke(adminOf(HOME), grantId(clerk, "CASH_COLLECT"), List.of("PAYMENT", "CERTIFICATE_FEE")).statusCode();
        int closedMissing = revoke(adminOf(HOME), grantId(closed, "CASH_COLLECT"), null).statusCode();
        int closedEmpty = revoke(adminOf(HOME), grantId(closed, "CASH_COLLECT"), List.of()).statusCode();
        int stoppedEmpty = revoke(adminOf(HOME), grantId(stopped, "CASH_COLLECT"), List.of()).statusCode();

        // then
        assertThat(List.of(clerkEmpty, clerkBoth, closedMissing, closedEmpty, stoppedEmpty)).containsExactly(409, 204, 400, 204, 204);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} 중에 {1} 회수")
    @org.junit.jupiter.params.provider.CsvSource({"열기, 개별", "열기, 저장", "닫기, 개별", "닫기, 저장", "직군, 개별", "직군, 저장"})
    @DisplayName("회수하는 사이 끝나지 않은 메뉴 변경이 있으면 기다렸다가 바뀐 메뉴로 다시 계산해 거절한다")
    void revokeWaitsForMenuChangeAndRechecks(String change, String way) throws Exception {
        // given
        Long nurse = staffOf("wait-nurse", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        grantPermission(nurse, HOME, "PAYMENT_VIEW");
        grantPermission(nurse, HOME, "CASH_COLLECT");
        if (change.equals("닫기")) {
            grantPermission(nurse, HOME, "FEE_VIEW");
        }
        Long grant = grantId(nurse, "CASH_COLLECT");
        List<String> seen = change.equals("닫기") ? List.of("PAYMENT", "CERTIFICATE_FEE") : List.of("PAYMENT");
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        boolean waited;
        int status;

        // when
        try (var other = jdbc.getDataSource().getConnection(); var sql = other.createStatement()) {
            other.setAutoCommit(false);
            if (change.equals("직군")) {
                sql.executeUpdate("UPDATE `user` SET role = 'STAFF' WHERE id = " + nurse);
            } else {
                sql.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + nurse + " FOR UPDATE").close();
                sql.executeUpdate(change.equals("열기")
                        ? "INSERT INTO finance_permission_grant (intt_cd, user_id, permission, granted_by, granted_at, grant_reason, active_marker) "
                        + "VALUES ('" + HOME + "', " + nurse + ", 'FEE_VIEW', " + admin + ", NOW(6), '업무 분담', 1)"
                        : "UPDATE finance_permission_grant SET active_marker = NULL, revoked_by = " + admin
                        + ", revoked_at = NOW(6) WHERE user_id = " + nurse + " AND permission = 'FEE_VIEW'");
            }
            var call = pool.submit(() -> way.equals("개별") ? revoke(adminOf(HOME), grant, seen).statusCode()
                    : menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW", "CASH_COLLECT"), List.of("PAYMENT_VIEW"), seen));
            Thread.sleep(1200);
            waited = !call.isDone();
            other.commit();
            status = call.get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(waited).as("앞선 변경을 기다림").isTrue();
        assertThat(status).isEqualTo(409);
        assertThat(activePermissions(nurse)).contains("CASH_COLLECT", "PAYMENT_VIEW");
        assertThat(userRevokeAudits(nurse)).isZero();
        if (!change.equals("직군")) {
            assertThat(collects(token)).containsExactly(true, change.equals("열기"));
        }
    }

    @Test
    @DisplayName("수납 입력 회수와 제증명 열기와 닫기가 서른 번 겹쳐도 확인한 메뉴와 다른 상태에서는 회수되지 않고 교착이 없다")
    void sharedRevokeRacesWithMenuChanges() throws Exception {
        // given
        String token = adminOf(HOME);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        List<Integer> revokes = new ArrayList<>();
        List<Integer> changes = new ArrayList<>();
        List<String> broken = new ArrayList<>();

        // when
        for (int round = 0; round < 30; round++) {
            Long nurse = staffOf("shared-race-" + round, "NURSE", HOME);
            boolean opens = round % 3 != 0;
            boolean single = round % 2 == 0;
            grantPermission(nurse, HOME, "PAYMENT_VIEW");
            grantPermission(nurse, HOME, "CASH_COLLECT");
            if (!opens) {
                grantPermission(nurse, HOME, "FEE_VIEW");
            }
            Long cash = grantId(nurse, "CASH_COLLECT");
            Long fee = opens ? null : grantId(nurse, "FEE_VIEW");
            boolean byForm = round % 3 == 1;
            List<String> seen = opens ? List.of("PAYMENT") : List.of("PAYMENT", "CERTIFICATE_FEE");
            var start = new java.util.concurrent.CountDownLatch(1);
            var revoking = pool.submit(() -> {
                start.await();
                return single ? revoke(token, cash, seen).statusCode()
                        : menu(token, nurse, "PAYMENT", List.of("PAYMENT_VIEW", "CASH_COLLECT"), List.of("PAYMENT_VIEW"), seen);
            });
            var changing = pool.submit(() -> {
                start.await();
                if (!opens) {
                    return revoke(token, fee, null).statusCode();
                }
                return byForm ? post("/api/finance-permissions", token,
                        "{\"userId\":" + nurse + ",\"permission\":\"FEE_VIEW\",\"reason\":\"업무 분담\"}").statusCode()
                        : menu(token, nurse, "CERTIFICATE_FEE", List.of("CASH_COLLECT"), List.of("FEE_VIEW", "CASH_COLLECT"));
            });
            start.countDown();
            int revoked = revoking.get(60, java.util.concurrent.TimeUnit.SECONDS);
            int changed = changing.get(60, java.util.concurrent.TimeUnit.SECONDS);
            revokes.add(revoked);
            changes.add(changed);
            List<String> left = activePermissions(nurse);
            Integer revokeFirst = jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant c JOIN finance_permission_grant f "
                    + "ON f.user_id = c.user_id AND f.permission = 'FEE_VIEW' WHERE c.user_id = ? AND c.permission = 'CASH_COLLECT' "
                    + "AND c.revoked_at IS NOT NULL AND c.revoked_at <= " + (opens ? "f.granted_at" : "f.revoked_at"), Integer.class, nurse);
            boolean consistent = revoked == 409 ? left.contains("CASH_COLLECT") && changed < 300
                    : revoked == 204 && !left.contains("CASH_COLLECT") && (changed == 409 || revokeFirst == 1);
            if (!consistent) {
                broken.add(round + " 회수 " + revoked + " 변경 " + changed + " 남음 " + left);
            }
        }
        pool.shutdown();

        // then
        assertThat(broken).isEmpty();
        assertThat(revokes).isSubsetOf(204, 409);
        assertThat(changes).isSubsetOf(201, 204, 409);
    }

    @Autowired
    private com.sleekydz86.finance.permission.grant.FinancePermissionService permissionService;

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} 직원")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"SUSPENDED", "RETIRED", "WAITING_APPROVAL"})
    @DisplayName("권한이 남아 있어도 사용 중이 아닌 계정은 권한 판정에서 거절한다")
    void menuPermissionNeedsActiveAccount(String status) {
        // given
        Long nurse = staffOf("menu-status", "NURSE", HOME);
        grantPermission(nurse, HOME, "PAYMENT_VIEW");
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of(HOME));
        com.sleekydz86.core.tenant.TenantContext.setTenantId(HOME);
        var view = com.sleekydz86.finance.permission.grant.FinancePermission.PAYMENT_VIEW;

        // when
        boolean active;
        boolean blocked;
        try {
            active = permissionService.isAllowed(nurse, view);
            jdbc.update("UPDATE `user` SET account_status = ? WHERE id = ?", status, nurse);
            blocked = permissionService.isAllowed(nurse, view);
        } finally {
            com.sleekydz86.core.tenant.TenantContext.clear();
        }

        // then
        assertThat(active).isTrue();
        assertThat(blocked).isFalse();
    }

    @Test
    @DisplayName("권한 관리자의 메뉴 추가와 개별 회수와 관리 권한 회수와 대상자 퇴직이 겹쳐도 교착이 없고 퇴직자는 막힌다")
    void menuRacesWithRevokeAndRetirementWithoutDeadlock() throws Exception {
        // given
        List<String> works = List.of("PAYMENT_VIEW", "PAYMENT_REGISTER", "PAYMENT_CANCEL");
        String first = token(homeStaff, "STAFF", HOME);
        Long second = staffOf("menu-second-manager", "STAFF", HOME);
        String secondToken = token(second, "STAFF", HOME);
        grantPermission(homeStaff, HOME, "PERMISSION_MANAGE");
        grantPermission(homeStaff, HOME, "PAYMENT_CANCEL");
        grantPermission(second, HOME, "PAYMENT_CANCEL");
        String reason = "{\"reason\":\"업무 조정\"}";
        var pool = java.util.concurrent.Executors.newFixedThreadPool(5);
        List<Integer> statuses = new ArrayList<>();
        List<Integer> retiredAccess = new ArrayList<>();

        // when
        for (int round = 0; round < 10; round++) {
            Long nurse = staffOf("menu-retire-" + round, "NURSE", HOME);
            String nurseToken = token(nurse, "NURSE", HOME);
            grantPermission(second, HOME, "PERMISSION_MANAGE");
            Long manageGrant = grantId(second, "PERMISSION_MANAGE");
            grantPermission(nurse, HOME, "PARKING_USE");
            Long single = grantId(nurse, "PARKING_USE");
            boolean retire = round % 2 == 0;
            List<java.util.concurrent.Callable<Integer>> works5 = List.of(
                    () -> menu(first, nurse, "PAYMENT", List.of(), works),
                    () -> menu(secondToken, nurse, "PAYMENT", List.of(), works),
                    () -> post("/api/finance-permissions/" + single + "/revoke", first, reason).statusCode(),
                    () -> post("/api/finance-permissions/" + manageGrant + "/revoke", adminOf(HOME), reason).statusCode(),
                    () -> retire ? post("/api/users/" + nurse + "/retire", adminOf(HOME), "").statusCode()
                            : get("/api/payment", nurseToken).statusCode());
            var start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Integer>> calls = new ArrayList<>();
            for (var work : works5) {
                calls.add(pool.submit(() -> {
                    start.await();
                    return work.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (var call : calls) {
                results.add(call.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            statuses.addAll(results);
            assertThat(results.get(0)).as("첫 관리자의 메뉴 추가").isIn(retire ? List.of(204, 400, 409) : List.of(204, 409));
            assertThat(results.get(1)).as("관리 권한을 잃는 관리자의 메뉴 추가").isIn(204, 400, 403, 409);
            assertThat(results.get(2)).as("개별 회수").isIn(retire ? List.of(204, 400) : List.of(204));
            assertThat(results.get(3)).as("관리 권한 회수").isEqualTo(204);
            if (retire) {
                assertThat(results.get(4)).as("퇴직").isEqualTo(200);
            } else {
                assertThat(results.subList(0, 2).stream().filter(status -> status == 204)).as("메뉴 추가는 한 번만").hasSize(1);
                assertThat(activePermissions(nurse)).containsExactlyInAnyOrderElementsOf(works);
            }
            if (retire) {
                retiredAccess.add(get("/api/payment", nurseToken).statusCode());
            }
        }
        pool.shutdown();

        // then
        assertThat(statuses).hasSize(50).isSubsetOf(200, 204, 400, 403, 404, 409);
        assertThat(retiredAccess).hasSize(5).containsOnly(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT user_id, permission FROM finance_permission_grant "
                + "WHERE active_marker = 1 GROUP BY user_id, permission HAVING COUNT(*) > 1) d", Integer.class)).isZero();
    }

    @Test
    @DisplayName("한 병원에서 받은 메뉴는 겸직하는 다른 병원에서 열리지 않고 정지하면 막히며 퇴직하면 모두 회수된다")
    void menuFollowsHospitalAndAccountStatus() throws Exception {
        // given
        Long nurse = staffOf("menu-shared", "NURSE", HOME);
        membership(nurse, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, OTHER));
        menu(adminOf(HOME), nurse, "PARKING_PASS", List.of(), List.of("PARKING_VIEW"));
        String token = token(nurse, "NURSE", HOME);

        // when
        int home = get("/api/parking-passes", token).statusCode();
        int other = get("/api/parking-passes", token(nurse, "NURSE", OTHER)).statusCode();
        int stopped = post("/api/users/" + nurse + "/deactivate", adminOf(HOME), "").statusCode();
        int whileStopped = get("/api/parking-passes", token).statusCode();
        int grantWhileStopped = menu(adminOf(HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW"));
        List<String> kept = activePermissions(nurse);
        int retired = post("/api/users/" + nurse + "/retire", adminOf(HOME), "").statusCode();

        // then
        assertThat(home).isEqualTo(200);
        assertThat(other).isEqualTo(403);
        assertThat(List.of(stopped, retired)).containsOnly(200);
        assertThat(whileStopped).isEqualTo(401);
        assertThat(grantWhileStopped).as("정지한 병원의 소속이 없어진다").isEqualTo(404);
        assertThat(kept).containsExactly("PARKING_VIEW");
        assertThat(activePermissions(nurse)).isEmpty();
    }

    @Test
    @DisplayName("두 메뉴가 함께 쓰는 수납 입력은 한 메뉴를 뺄 때 남지만 뺀 메뉴의 수납은 막힌다")
    void sharedPermissionStaysButClosedMenuIsBlocked() throws Exception {
        // given
        Long nurse = staffOf("menu-shared-work", "NURSE", HOME);
        String token = token(nurse, "NURSE", HOME);
        List<String> payment = List.of("PAYMENT_VIEW", "CASH_COLLECT");
        List<String> fee = List.of("FEE_VIEW", "CASH_COLLECT");
        menu(adminOf(HOME), nurse, "PAYMENT", List.of(), payment);
        menu(adminOf(HOME), nurse, "CERTIFICATE_FEE", List.of("CASH_COLLECT"), fee);

        // when
        int removed = menu(adminOf(HOME), nurse, "CERTIFICATE_FEE", fee, List.of());
        int feePay = post("/api/certificate-fees/1/pay", token, "{\"version\":0,\"paymentMethod\":\"CASH\",\"paidAmount\":1000}").statusCode();
        List<String> kept = activePermissions(nurse);
        int last = menu(adminOf(HOME), nurse, "PAYMENT", payment, List.of(), List.of("PAYMENT"));

        // then
        assertThat(List.of(removed, last)).containsOnly(204);
        assertThat(feePay).isEqualTo(403);
        assertThat(kept).containsExactly("CASH_COLLECT", "PAYMENT_VIEW");
        assertThat(activePermissions(nurse)).isEmpty();
    }

    @Test
    @DisplayName("메뉴 추가와 회수의 감사 기록에는 처리자와 대상자와 사유와 전후 권한과 시각이 남는다")
    void menuChangeIsAudited() throws Exception {
        // given
        Long nurse = staffOf("menu-audit", "NURSE", HOME);

        // when
        menu(adminOf(HOME), nurse, "PAYMENT", List.of(), List.of("PAYMENT_VIEW", "PAYMENT_REFUND"));
        menu(adminOf(HOME), nurse, "PAYMENT", List.of("PAYMENT_VIEW", "PAYMENT_REFUND"), List.of("PAYMENT_VIEW"));

        // then
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT user_id, before_data, after_data, created_at FROM audit_log "
                + "WHERE entity_type = 'FinancePermissionMenu' AND entity_id = ? ORDER BY id", String.valueOf(nurse));
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> {
            assertThat(((Number) row.get("user_id")).longValue()).isEqualTo(admin);
            assertThat(row.get("created_at")).isNotNull();
            JsonNode after = json.readTree(String.valueOf(row.get("after_data")));
            assertThat(after.get("targetUserId").asLong()).isEqualTo(nurse);
            assertThat(after.get("institution").asText()).isEqualTo(HOME);
            assertThat(after.get("reason").asText()).isEqualTo("창구 지원");
        });
        assertThat(json.readTree(String.valueOf(rows.get(0).get("before_data"))).get("permissions")).isEmpty();
        assertThat(json.readTree(String.valueOf(rows.get(0).get("after_data"))).get("permissions")).hasSize(2);
        assertThat(json.readTree(String.valueOf(rows.get(1).get("before_data"))).get("permissions")).hasSize(2);
        assertThat(json.readTree(String.valueOf(rows.get(1).get("after_data"))).get("permissions")).hasSize(1);
    }

    @Test
    @DisplayName("같은 메뉴를 동시에 추가하고 회수해도 한 건만 반영되고 여러 직원을 동시에 바꿔도 교착이 없다")
    void concurrentMenuChangesNeitherDuplicateNorDeadlock() throws Exception {
        // given
        List<Long> nurses = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            nurses.add(staffOf("menu-race-" + index, "NURSE", HOME));
        }
        String token = adminOf(HOME);
        List<String> works = MENU_WORKS.get("PAYMENT");
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        List<List<Integer>> pairs = new ArrayList<>();
        List<Integer> singles = new ArrayList<>();

        // when
        for (int round = 0; round < 10; round++) {
            for (List<List<String>> step : List.of(List.of(List.<String>of(), works), List.of(works, List.<String>of()))) {
                var start = new java.util.concurrent.CountDownLatch(1);
                List<java.util.concurrent.Future<Integer>> calls = new ArrayList<>();
                for (Long nurse : nurses) {
                    for (int twice = 0; twice < 2; twice++) {
                        calls.add(pool.submit(() -> {
                            start.await();
                            return menu(token, nurse, "PAYMENT", step.get(0), step.get(1), step.get(1).isEmpty() ? List.of("PAYMENT") : null);
                        }));
                    }
                }
                start.countDown();
                for (int index = 0; index < calls.size(); index += 2) {
                    pairs.add(java.util.stream.Stream.of(calls.get(index).get(60, java.util.concurrent.TimeUnit.SECONDS),
                            calls.get(index + 1).get(60, java.util.concurrent.TimeUnit.SECONDS)).sorted().toList());
                }
            }
            Long nurse = nurses.get(0);
            var start = new java.util.concurrent.CountDownLatch(1);
            var byMenu = pool.submit(() -> {
                start.await();
                return menu(token, nurse, "PAYMENT", List.of(), works);
            });
            var byForm = pool.submit(() -> {
                start.await();
                return post("/api/finance-permissions", token,
                        "{\"userId\":" + nurse + ",\"permission\":\"PAYMENT_REFUND\",\"reason\":\"창구 지원\"}").statusCode();
            });
            start.countDown();
            singles.add(byMenu.get(60, java.util.concurrent.TimeUnit.SECONDS));
            singles.add(byForm.get(60, java.util.concurrent.TimeUnit.SECONDS));
            jdbc.update("UPDATE finance_permission_grant SET active_marker = NULL WHERE user_id = ?", nurse);
        }
        pool.shutdown();

        // then
        assertThat(pairs).hasSize(80).containsOnly(List.of(204, 409));
        assertThat(singles).hasSize(20).isSubsetOf(201, 204, 400, 409);
        assertThat(singles).anyMatch(status -> status < 300);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant WHERE active_marker = 1", Integer.class)).isZero();
    }

    private List<String> wardPaths(String type) {
        jdbc.update("INSERT INTO department (department_code, department_name) SELECT 'WARD', '병동내과' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM department WHERE department_code = 'WARD')");
        Long department = jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'WARD'", Long.class);
        Long checkIn = assignedCheckIn(homePatientA, homeDoctor, department, "COMPLETED");
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, "
                + "treatment_comment, department_id, intt_cd, created_date, last_modified_date) VALUES (?, ?, ?, ?, 'IN_PROGRESS', NOW(6), "
                + "'회진 때 다시 확인', ?, ?, '2026-12-01 09:10:11', '2026-12-02 10:11:12')",
                checkIn, homePatientA, homeDoctor, type, department, HOME);
        Long treatment = jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments", Long.class);
        String table = "INPATIENT".equals(type) ? "in_treatments" : "emergency_treatments";
        jdbc.update("INSERT INTO " + table + " (treatment_id, check_in_id, treatment_status, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, ?, 'PENDING', ?, '2026-12-03 11:12:13', '2026-12-04 12:13:14')",
                treatment, checkIn, HOME);
        String base = "/api/treatment/" + type.toLowerCase();
        return List.of(base + "/treatment/" + treatment, base + "/checkin/" + checkIn);
    }

    private Long homeMember(String loginId, String role) {
        Long userId = user(loginId, role, HOME);
        membership(userId, jdbc.queryForObject("SELECT institution_id FROM institution WHERE institution_code = ?", Long.class, HOME));
        return userId;
    }

    private static void collectNames(JsonNode node, java.util.Set<String> names) {
        node.properties().forEach(entry -> names.add(entry.getKey()));
        node.forEach(child -> collectNames(child, names));
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"INPATIENT", "EMERGENCY"})
    @DisplayName("입원과 응급 진료 조회는 허용된 직군에게 진료 항목만 주고 개인정보와 비밀번호 항목은 아예 싣지 않는다")
    void wardReadCarriesOnlyCareFields(String type) throws Exception {
        // given
        List<String> paths = wardPaths(type);
        Map<String, String> tokens = Map.of("STAFF", token(homeStaff, "STAFF", HOME), "DOCTOR", token(homeDoctor, "DOCTOR", HOME),
                "NURSE", token(homeMember("ward-nurse", "NURSE"), "NURSE", HOME), "ADMIN", token(admin, "ADMIN", HOME));

        for (String path : paths) {
            for (Map.Entry<String, String> caller : tokens.entrySet()) {
                // when
                HttpResponse<String> response = get(path, caller.getValue());
                JsonNode body = json.readTree(response.body());
                JsonNode row = body.isArray() ? body.path(0) : body;
                java.util.Set<String> names = new java.util.TreeSet<>();
                collectNames(body, names);

                // then
                String where = caller.getKey() + " " + path;
                assertThat(response.statusCode()).as(where).isEqualTo(200);
                assertThat(names).as(where).containsExactlyInAnyOrder("treatmentId", "patientNo", "patientName", "doctorId", "doctorName",
                        "departmentId", "departmentName", "checkInId", "treatmentType", "treatmentStatus", "treatmentDate",
                        "treatmentStartTime", "treatmentEndTime", "treatmentComment", "cancelReason", "createdDate", "lastModifiedDate");
                for (String hidden : List.of(SYNTHETIC_HOME_RRN_A, SYNTHETIC_HOME_RRN_A.replace("-", ""), "010-0000-0001", "01000000001",
                        "synthetic-repro-1@example.com", "synthetic-not-a-password")) {
                    assertThat(response.body().contains(hidden)).as(where + " 민감 값이 응답에 있음").isFalse();
                }
                assertThat(row.path("patientNo").asLong()).isEqualTo(homePatientA);
                assertThat(row.path("patientName").asText()).isEqualTo(HOME_NAME_A);
                assertThat(row.path("doctorId").asLong()).isEqualTo(homeDoctor);
                assertThat(row.path("departmentName").asText()).isEqualTo("병동내과");
                assertThat(row.path("departmentId").asLong()).isPositive();
                assertThat(paths).contains("/api/treatment/" + type.toLowerCase() + "/treatment/" + row.path("treatmentId").asLong(),
                        "/api/treatment/" + type.toLowerCase() + "/checkin/" + row.path("checkInId").asLong());
                assertThat(row.path("treatmentType").asText()).isEqualTo(type);
                assertThat(row.path("treatmentStatus").asText()).isEqualTo("IN_PROGRESS");
                assertThat(row.path("treatmentComment").asText()).isEqualTo("회진 때 다시 확인");
                assertThat(row.path("cancelReason").isNull()).isTrue();
                assertThat(row.path("treatmentDate").asText()).isNotBlank();
                assertThat(row.path("createdDate").asText()).startsWith("2026-12-01T09:10:11");
                assertThat(row.path("lastModifiedDate").asText()).startsWith("2026-12-02T10:11:12");
            }
        }
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"INPATIENT", "EMERGENCY"})
    @DisplayName("입원과 응급 진료는 다른 병원 직원과 허용되지 않은 직군과 토큰 없는 요청에 보이지 않는다")
    void wardReadIsClosedToOthers(String type) throws Exception {
        // given
        List<String> paths = wardPaths(type);
        String outsider = token(otherDoctor, "DOCTOR", OTHER);
        jdbc.update("UPDATE treatments SET cancel_reason = '전원 결정' WHERE treatment_comment = '회진 때 다시 확인'");
        List<String> refused = List.of(token(homeMember("ward-pharmacist", "PHARMACIST"), "PHARMACIST", HOME),
                token(homeMember("ward-records", "MEDICAL_RECORDS"), "MEDICAL_RECORDS", HOME));

        // when
        HttpResponse<String> otherByTreatment = get(paths.get(0), outsider);
        HttpResponse<String> otherByCheckIn = get(paths.get(1), outsider);
        String ownNurse = get(paths.get(0), token(homeMember("ward-nurse", "NURSE"), "NURSE", HOME)).body();
        List<HttpResponse<String>> closed = new ArrayList<>();
        for (String path : paths) {
            for (String token : refused) {
                closed.add(get(path, token));
            }
            closed.add(client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        List<Integer> statuses = closed.stream().map(HttpResponse::statusCode).toList();
        List<String> bodies = new ArrayList<>(closed.stream().map(HttpResponse::body).toList());
        bodies.addAll(List.of(otherByTreatment.body(), otherByCheckIn.body()));

        // then
        assertThat(json.readTree(ownNurse).path("cancelReason").asText()).as("같은 병원 간호사").isEqualTo("전원 결정");
        assertThat(otherByTreatment.statusCode()).isEqualTo(404);
        assertThat(otherByCheckIn.statusCode()).isEqualTo(200);
        assertThat(json.readTree(otherByCheckIn.body())).isEmpty();
        assertThat(bodies.stream().filter(body -> body.contains("전원 결정") || body.contains("회진 때 다시 확인")
                || body.contains("cancelReason") || body.contains("revisionNo")).count()).as("진료 내용이 실린 거절 응답 수").isZero();
        assertThat(statuses).as("허용되지 않은 두 직군은 403 이고 토큰이 없으면 401").containsExactly(403, 403, 401, 403, 403, 401);
    }

    private HttpResponse<String> reserveWithKey(String token, String requestKey, Long patientNo, Long doctor,
                                                java.time.LocalDateTime at) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api/reservation/register"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("X-Idempotency-Key", requestKey)
                .POST(HttpRequest.BodyPublishers.ofString("{\"patientNo\":" + patientNo + ",\"userId\":" + doctor
                        + ",\"reservationDate\":\"" + minute(at) + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static java.time.LocalDateTime visitAt(int hour) {
        return java.time.LocalDate.now().plusDays(3).atTime(hour, 30);
    }

    private long reservationNo(HttpResponse<String> response) throws IOException {
        return json.readTree(response.body()).path("reservationId").asLong();
    }

    private void assertSameReservation(HttpResponse<String> first, HttpResponse<String> repeated) throws IOException {
        var expected = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(first.body());
        var actual = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(repeated.body());
        for (String field : List.of("createdDate", "lastModifiedDate")) {
            assertThat(java.time.LocalDateTime.parse(actual.remove(field).asText())).as(field)
                    .isCloseTo(java.time.LocalDateTime.parse(expected.remove(field).asText()),
                            org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
        }
        assertThat(actual).isEqualTo(expected);
    }

    private int reservationRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reservation", Integer.class);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "담당의 진료과 {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("같은 요청 키로 같은 예약을 다시 보내면 처음 예약 번호를 돌려주고 예약은 한 건만 남는다")
    void repeatedReservationKeepsFirstNumber(boolean department) throws Exception {
        // given
        if (department) {
            departmentOf(homeDoctor);
        }
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> first = reserveWithKey(staff, "form-0001", homePatientA, homeDoctor, visitAt(10));
        HttpResponse<String> second = reserveWithKey(staff, "form-0001", homePatientA, homeDoctor, visitAt(10));
        HttpResponse<String> third = reserveWithKey(staff, "form-0001", homePatientA, homeDoctor, visitAt(10));

        // then
        assertThat(List.of(first.statusCode(), second.statusCode(), third.statusCode())).containsExactly(201, 201, 201);
        assertThat(reservationNo(first)).isPositive();
        assertThat(List.of(reservationNo(second), reservationNo(third))).containsOnly(reservationNo(first));
        assertSameReservation(first, second);
        assertSameReservation(first, third);
        assertThat(reservationRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 요청 키로 동시에 네 번 보내도 모두 같은 예약 번호를 받고 예약은 한 건만 남는다")
    void simultaneousReservationsShareOneNumber() throws Exception {
        // given
        departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        var gate = new java.util.concurrent.CyclicBarrier(4);
        List<HttpResponse<String>> answers = new ArrayList<>();

        // when
        try {
            List<java.util.concurrent.Future<HttpResponse<String>>> requests = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                requests.add(pool.submit(() -> {
                    gate.await(30, java.util.concurrent.TimeUnit.SECONDS);
                    return reserveWithKey(staff, "form-0002", homePatientA, homeDoctor, visitAt(10));
                }));
            }
            for (var request : requests) {
                answers.add(request.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdown();
        }

        // then
        assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(201);
        java.util.Set<Long> numbers = new java.util.TreeSet<>();
        for (HttpResponse<String> answer : answers) {
            numbers.add(reservationNo(answer));
        }
        assertThat(numbers).hasSize(1).doesNotContain(0L);
        assertThat(reservationRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("처음 요청이 오래 걸리는 동안 같은 요청이 다시 와도 예약은 한 건이고 끝난 뒤에는 처음 예약 번호를 돌려준다")
    void retryDuringSlowRegistrationAddsNothing() throws Exception {
        // given
        departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        java.util.concurrent.Callable<HttpResponse<String>> request =
                () -> reserveWithKey(staff, "form-0011", homePatientA, homeDoctor, visitAt(10));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        HttpResponse<String> first;
        HttpResponse<String> during;
        List<String> leftWhileProcessing;

        // when
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT user_institution_id FROM user_institution WHERE user_id = " + homeDoctor + " FOR UPDATE").close();
                var slow = pool.submit(request);
                for (int waited = 0; waited < 50 && redis.keys("idempotency:*").isEmpty(); waited++) {
                    Thread.sleep(100);
                }
                var retry = pool.submit(request);
                leftWhileProcessing = originalsLeftInRedis();
                for (int waited = 0; waited < 80 && !retry.isDone(); waited++) {
                    Thread.sleep(100);
                }
                assertThat(slow.isDone()).as("처음 요청은 아직 처리 중").isFalse();
                connection.commit();
                first = slow.get(30, java.util.concurrent.TimeUnit.SECONDS);
                during = retry.get(30, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdown();
        }
        HttpResponse<String> after = request.call();

        // then
        assertThat(reservationRows()).as("예약 건수").isEqualTo(1);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(during.statusCode()).isEqualTo(409);
        assertThat(leftWhileProcessing).as("처리하는 동안 Redis 에 남은 원문 항목").isEmpty();
        assertThat(json.readTree(during.body()).path("message").asText()).contains("처리하고 있습니다");
        assertThat(after.statusCode()).isEqualTo(201);
        assertThat(reservationNo(after)).isEqualTo(reservationNo(first));
    }

    @Test
    @DisplayName("같은 요청 키로 시각이나 환자나 담당의를 바꿔 보내면 거절하고 앞의 예약을 돌려주지 않는다")
    void sameKeyWithOtherContentIsRefused() throws Exception {
        // given
        Long second = secondDoctor(departmentOf(homeDoctor));
        String staff = token(homeStaff, "STAFF", HOME);
        HttpResponse<String> first = reserveWithKey(staff, "form-0003", homePatientA, homeDoctor, visitAt(10));

        // when
        List<HttpResponse<String>> changed = List.of(
                reserveWithKey(staff, "form-0003", homePatientA, homeDoctor, visitAt(11)),
                reserveWithKey(staff, "form-0003", homePatientB, homeDoctor, visitAt(10)),
                reserveWithKey(staff, "form-0003", homePatientA, second, visitAt(10)),
                reserveWithKey(staff, "form-0003", homePatientA, null, visitAt(10)));
        HttpResponse<String> repeated = reserveWithKey(staff, "form-0003", homePatientA, homeDoctor, visitAt(10));

        // then
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(changed).extracting(HttpResponse::statusCode).containsOnly(409);
        assertThat(changed).allMatch(response -> !response.body().contains("reservationId") && !response.body().contains(HOME_NAME_A));
        assertThat(repeated.statusCode()).isEqualTo(201);
        assertThat(reservationNo(repeated)).isEqualTo(reservationNo(first));
        assertThat(reservationRows()).isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "담당의 진료과 {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("병원을 바꾼 관리자가 같은 요청 키를 보내도 앞 병원의 예약을 받지 않고 그 병원의 새 예약으로 처리한다")
    void otherInstitutionNeverReceivesEarlierReservation(boolean department) throws Exception {
        // given
        if (department) {
            departmentOf(homeDoctor);
        }
        HttpResponse<String> first = reserveWithKey(adminOf(HOME), "form-0004", homePatientA, homeDoctor, visitAt(10));

        // when
        HttpResponse<String> samePatient = reserveWithKey(adminOf(OTHER), "form-0004", homePatientA, homeDoctor, visitAt(10));
        HttpResponse<String> ownPatient = reserveWithKey(adminOf(OTHER), "form-0004", otherPatient, otherDoctor, visitAt(10));
        HttpResponse<String> back = reserveWithKey(adminOf(HOME), "form-0004", homePatientA, homeDoctor, visitAt(10));

        // then
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(samePatient.statusCode()).isEqualTo(404);
        assertThat(samePatient.body()).doesNotContain("reservationId").doesNotContain(HOME_NAME_A);
        assertThat(ownPatient.statusCode()).isEqualTo(201);
        assertThat(reservationNo(ownPatient)).isNotEqualTo(reservationNo(first));
        assertThat(back.statusCode()).isEqualTo(201);
        assertThat(reservationNo(back)).isEqualTo(reservationNo(first));
        assertThat(jdbc.queryForList("SELECT intt_cd FROM reservation ORDER BY reservation_id", String.class)).containsExactly(HOME, OTHER);
    }

    @Test
    @DisplayName("다른 직원과 다른 요청 키와 요청 키가 없는 같은 시각 예약은 그대로 409 로 거절한다")
    void onlyTheSameRequestIsRepeated() throws Exception {
        // given
        departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        String nurse = token(staffOf("visit-nurse", "NURSE", HOME), "NURSE", HOME);
        int first = reserveWithKey(staff, "form-0005", homePatientA, homeDoctor, visitAt(10)).statusCode();

        // when
        HttpResponse<String> otherMember = reserveWithKey(nurse, "form-0005", homePatientA, homeDoctor, visitAt(10));
        HttpResponse<String> otherKey = reserveWithKey(staff, "form-0006", homePatientA, homeDoctor, visitAt(10));
        HttpResponse<String> withoutKey = reserve(staff, homePatientA, homeDoctor, minute(visitAt(10)));
        HttpResponse<String> againWithoutKey = reserve(staff, homePatientA, homeDoctor, minute(visitAt(10)));

        // then
        assertThat(first).isEqualTo(201);
        assertThat(List.of(otherMember, otherKey, withoutKey, againWithoutKey)).allSatisfy(response -> {
            assertThat(response.statusCode()).isEqualTo(409);
            assertThat(json.readTree(response.body()).path("message").asText()).isEqualTo("이미 예약된 시간입니다.");
        });
        assertThat(reservationRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("그 뒤에 취소하거나 시각을 옮긴 예약은 같은 요청 키로 다시 보내도 성공으로 답하지 않고 새 예약도 만들지 않는다")
    void changedReservationIsNotRepeated() throws Exception {
        // given
        departmentOf(homeDoctor);
        String staff = token(homeStaff, "STAFF", HOME);
        long cancelled = reservationNo(reserveWithKey(staff, "form-0007", homePatientA, homeDoctor, visitAt(10)));
        long moved = reservationNo(reserveWithKey(staff, "form-0008", homePatientB, homeDoctor, visitAt(10)));
        int cancel = post("/api/reservation/" + cancelled + "/cancel", staff, "{\"cancelReason\":\"환자 요청\"}").statusCode();
        int move = move(staff, moved, minute(visitAt(15)));

        // when
        int afterCancel = reserveWithKey(staff, "form-0007", homePatientA, homeDoctor, visitAt(10)).statusCode();
        int afterMove = reserveWithKey(staff, "form-0008", homePatientB, homeDoctor, visitAt(10)).statusCode();

        // then
        assertThat(List.of(cancel, move)).containsOnly(200);
        assertThat(List.of(afterCancel, afterMove)).containsOnly(409);
        assertThat(jdbc.queryForList("SELECT CONCAT(reservation_id, ' ', reservation_status) FROM reservation ORDER BY reservation_id", String.class))
                .containsExactly(cancelled + " CANCELLED", moved + " PENDING");
    }

    @Test
    @DisplayName("등록에 실패한 요청 키는 내용을 고쳐 다시 쓸 수 있고 형식이 맞지 않는 요청 키는 거절한다")
    void failedRegistrationReleasesTheKey() throws Exception {
        // given
        departmentOf(homeDoctor);
        leave(homeDoctor, HOME, visitAt(10).toLocalDate(), "APPROVED");
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> onLeave = reserveWithKey(staff, "form-0009", homePatientA, homeDoctor, visitAt(10));
        int corrected = reserveWithKey(staff, "form-0009", homePatientA, homeDoctor, visitAt(10).plusDays(1)).statusCode();
        int malformed = reserveWithKey(staff, "bad key", homePatientB, homeDoctor, visitAt(10).plusDays(1)).statusCode();

        // then
        assertThat(onLeave.statusCode()).isEqualTo(400);
        assertThat(onLeave.body()).contains("휴진");
        assertThat(corrected).isEqualTo(201);
        assertThat(malformed).isEqualTo(400);
        assertThat(reservationRows()).isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "담당의 진료과 {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("중복 확인 저장소에는 환자 번호와 시각과 담당의 번호와 예약 번호만 남고 환자 이름과 주민번호와 연락처와 이메일은 남지 않는다")
    void storedRequestHoldsOnlyTheNumber(boolean department) throws Exception {
        // given
        if (department) {
            departmentOf(homeDoctor);
        }
        String staff = token(homeStaff, "STAFF", HOME);

        // when
        HttpResponse<String> first = reserveWithKey(staff, "form-0010", homePatientA, homeDoctor, visitAt(10));
        List<String> stored = redis.keys("idempotency:*").stream().map(key -> redis.opsForValue().get(key)).toList();

        // then
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(stored).hasSize(1);
        Map<String, String> hidden = new java.util.TreeMap<>(Map.of("환자 이름", HOME_NAME_A, "주민번호", SYNTHETIC_HOME_RRN_A,
                "전화번호", "010-0000-0001", "숫자만 적은 전화번호", "01000000001", "이메일", "synthetic-repro-1@example.com",
                "비밀번호 자리 값", "synthetic-not-a-password"));
        hidden.values().removeIf(value -> !stored.getFirst().contains(value));
        assertThat(hidden.keySet()).as("저장소에 남은 개인정보 항목").isEmpty();
        assertThat(stored.getFirst().equals(homePatientA + ":" + visitAt(10) + ":" + homeDoctor + "=" + reservationNo(first)))
                .as("저장소에 정해진 항목과 예약 번호만 남음").isTrue();
    }

    private List<String> redisTexts(String key) {
        org.springframework.data.redis.connection.DataType type = redis.type(key);
        List<String> texts = new java.util.ArrayList<>();
        switch (type) {
            case STRING -> texts.add(redis.opsForValue().get(key));
            case HASH -> redis.opsForHash().entries(key).forEach((field, value) -> texts.addAll(List.of(String.valueOf(field), String.valueOf(value))));
            case SET -> texts.addAll(redis.opsForSet().members(key));
            case LIST -> texts.addAll(redis.opsForList().range(key, 0, -1));
            case ZSET -> texts.addAll(redis.opsForZSet().range(key, 0, -1));
            case NONE -> { }
            default -> throw new IllegalStateException("확인할 수 없는 Redis 자료 종류 " + type);
        }
        texts.removeIf(java.util.Objects::isNull);
        return texts;
    }

    private List<String> originalsLeftInRedis() {
        Map<String, List<String>> originals = new java.util.TreeMap<>(Map.of("환자 이름", List.of(HOME_NAME_A),
                "주민번호", List.of(SYNTHETIC_HOME_RRN_A, SYNTHETIC_HOME_RRN_A.replace("-", "")),
                "연락처", List.of("010-0000-0001", "01000000001"), "이메일", List.of("synthetic-repro-1@example.com")));
        List<String> left = new java.util.ArrayList<>();
        for (String key : redis.keys("*")) {
            List<String> values = redisTexts(key);
            originals.forEach((item, forms) -> {
                if (forms.stream().anyMatch(key::contains)) {
                    left.add("키 이름의 " + item);
                }
                if (forms.stream().anyMatch(form -> values.stream().anyMatch(value -> value.contains(form)))) {
                    left.add("값의 " + item);
                }
            });
        }
        return left.stream().distinct().sorted().toList();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "담당의 진료과 {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("예약을 등록하고 다시 보내고 취소해도 Redis 의 키 이름과 값 어디에도 환자 이름과 주민번호와 연락처와 이메일 원문이 없다")
    void redisKeepsNoPatientOriginals(boolean department) throws Exception {
        // given
        if (department) {
            departmentOf(homeDoctor);
        }
        String staff = token(homeStaff, "STAFF", HOME);
        String body = "{\"cancelReason\":\"환자 요청\"}";

        // when
        HttpResponse<String> first = reserveWithKey(staff, "form-0012", homePatientA, homeDoctor, visitAt(10));
        List<String> afterFirst = originalsLeftInRedis();
        reserveWithKey(staff, "form-0012", homePatientA, homeDoctor, visitAt(10));
        reserveWithKey(staff, "form-0012", homePatientA, homeDoctor, visitAt(11));
        reserve(staff, homePatientA, homeDoctor, minute(visitAt(12)));
        int cancelled = post("/api/reservation/" + reservationNo(first) + "/cancel", staff, body).statusCode();
        List<String> afterAll = originalsLeftInRedis();

        // then
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(cancelled).isLessThan(300);
        assertThat(redis.keys("*")).as("검사할 Redis 기록이 있음").isNotEmpty();
        assertThat(afterFirst).as("등록 뒤 Redis 에 남은 원문 항목").isEmpty();
        assertThat(afterAll).as("취소까지 마친 뒤 Redis 에 남은 원문 항목").isEmpty();
    }

    private Long examinationOf(String institution, String name) {
        jdbc.update("INSERT INTO examination (examination_name, examination_type, examination_location, examination_price, intt_cd, "
                + "created_date, last_modified_date) VALUES (?, '영상', '2층', 5000, ?, NOW(6), NOW(6))", name, institution);
        return jdbc.queryForObject("SELECT MAX(examination_id) FROM examination", Long.class);
    }

    @Test
    @DisplayName("지운 검사와 처음부터 없는 검사와 다른 병원 검사는 똑같이 404 로 답하고 볼 수 없는 직군은 403 이다")
    void missingExaminationIsNotFound() throws Exception {
        // given
        Long kept = examinationOf(HOME, "흉부 촬영");
        Long removed = examinationOf(HOME, "복부 초음파");
        Long foreign = examinationOf(OTHER, "무릎 촬영");
        String staff = token(homeStaff, "STAFF", HOME);
        String read = "/api/examination/read/";
        int beforeDelete = get(read + removed, staff).statusCode();
        int deleted = post("/api/examination/delete/" + removed + "?reason=" + encode("중복 등록"), adminOf(HOME), "").statusCode();

        // when
        List<HttpResponse<String>> missing = List.of(get(read + removed, staff), get(read + (foreign + 1000), staff), get(read + foreign, staff),
                get(read + removed, adminOf(HOME)), get(read + foreign, adminOf(HOME)));
        int existing = get(read + kept, staff).statusCode();
        int ownInstitution = get(read + foreign, adminOf(OTHER)).statusCode();
        String pharmacist = token(staffOf("exam-pharmacist", "PHARMACIST", HOME), "PHARMACIST", HOME);
        List<Integer> refused = List.of(get(read + kept, pharmacist).statusCode(), get(read + removed, pharmacist).statusCode(),
                get(read + kept, adminOf(null)).statusCode(), get(read + removed, adminOf(null)).statusCode());

        // then
        assertThat(List.of(beforeDelete, deleted, existing, ownInstitution)).containsOnly(200);
        assertThat(missing).extracting(HttpResponse::statusCode).containsOnly(404);
        for (HttpResponse<String> response : missing) {
            assertThat(json.readTree(response.body()).path("message").asText()).isEqualTo("해당 검사 정보가 없습니다.");
            assertThat(response.body()).doesNotContain("무릎 촬영").doesNotContain("복부 초음파");
        }
        assertThat(refused).containsOnly(403);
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
                    byte[] reply = "{\"eligible\":false}".getBytes(StandardCharsets.UTF_8);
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
