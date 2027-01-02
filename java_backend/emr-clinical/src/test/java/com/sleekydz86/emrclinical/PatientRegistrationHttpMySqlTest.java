package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.masking.interceptor.SensitiveDataInterceptor;
import com.sleekydz86.domain.patient.controller.PatientController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientRegistrationHttpMySqlTest {

    private static final String RRN = "880202-2345678";
    private static final String OTHER_RRN = "880303-1456789";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("patient_http")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired
    private PatientController patientController;

    @Autowired
    private SensitiveDataInterceptor sensitiveDataInterceptor;

    @Autowired
    private AuthInterceptor authInterceptor;

    @Autowired
    private BlindIndexService blindIndexService;

    @Autowired
    private com.sleekydz86.core.common.exception.AuthUserResolver authUserResolver;

    @Autowired
    private com.sleekydz86.core.security.jwt.JwtUtil jwtUtil;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private MockMvc mockMvc;
    private Logger root;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(patientController)
                .setControllerAdvice(new GlobalExceptionHandler(), sensitiveDataInterceptor)
                .addInterceptors(authInterceptor)
                .setCustomArgumentResolvers(authUserResolver)
                .build();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        loginAs("STAFF");
    }

    @AfterEach
    void cleanUp() {
        root.detachAppender(logs);
        SecurityContextHolder.clearContext();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM patient_number_counter");
    }

    private void loginAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static String body(String name, String rrn, int index) {
        return "{\"patientName\":\"" + name + "\",\"patientRrn\":\"" + rrn + "\",\"patientGender\":\"F\","
                + "\"patientBirth\":\"1988-02-02\",\"patientEmail\":\"http-" + index + "@example.com\","
                + "\"patientTel\":\"010-5000-000" + index + "\",\"patientForeign\":\"N\"}";
    }

    private MockHttpServletResponse register(String json) throws Exception {
        return mockMvc.perform(post("/api/patient/register")
                        .header("Authorization", "Bearer " + jwtUtil.generateAccessToken(77L, "STAFF", "T001").getValue()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse();
    }

    private Long patientRows() {
        return new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM patient", Long.class);
    }

    private List<Long> recordedBy() {
        return new JdbcTemplate(dataSource).queryForList("SELECT user_id FROM audit_log WHERE action_type = 'CREATE' AND entity_type = 'Patient'", Long.class);
    }

    private List<String> renderedLogs() {
        return logs.list.stream().map(event -> {
            StringBuilder text = new StringBuilder(event.getFormattedMessage());
            for (IThrowableProxy cause = event.getThrowableProxy(); cause != null; cause = cause.getCause()) {
                text.append(' ').append(cause.getMessage());
            }
            return text.toString();
        }).toList();
    }

    private void assertNoSecretIn(String text, String rrn) {
        assertThat(text).doesNotContain(rrn).doesNotContain(rrn.replace("-", ""))
                .doesNotContain(blindIndexService.hmacRrn(rrn));
    }

    @Test
    @DisplayName("간호사 정상 등록은 201이고 응답의 주민번호는 역할 규칙표대로 뒷자리를 가린다")
    void registerReturnsCreatedWithMaskedRrnForNurse() throws Exception {
        // given
        loginAs("NURSE");

        // when
        MockHttpServletResponse response = register(body("정상환자", RRN, 1));

        // then
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(content).contains("880202-2******");
        assertNoSecretIn(content, RRN);
        assertThat(recordedBy()).containsExactly(77L);
        assertThat(patientRows()).isEqualTo(1L);
    }

    @Test
    @DisplayName("같은 주민번호 두 번째 등록은 409 DUPLICATE_ERROR이고 응답과 로그에 주민번호와 해시가 없다")
    void duplicateRrnReturnsConflict() throws Exception {
        // given
        register(body("첫환자", RRN, 1));

        // when
        MockHttpServletResponse response = register(body("둘째환자", RRN, 2));

        // then
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                .isEqualTo("DUPLICATE_ERROR 이미 등록된 주민등록번호입니다.");
        assertThat(content).contains("DUPLICATE_ERROR");
        assertNoSecretIn(content, RRN);
        renderedLogs().forEach(line -> assertNoSecretIn(line, RRN));
        assertThat(patientRows()).isEqualTo(1L);
    }

    @Test
    @DisplayName("카운터 줄이 없으면 500이고 응답에 내부 메시지가 없으며 환자는 생기지 않는다")
    void missingCounterReturnsServerError() throws Exception {
        // given
        new JdbcTemplate(dataSource).update("DELETE FROM patient_number_counter");

        // when
        MockHttpServletResponse response = register(body("카운터없음", RRN, 1));

        // then
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(content).contains("INTERNAL_SERVER_ERROR").doesNotContain("카운터");
        assertNoSecretIn(content, RRN);
        assertThat(patientRows()).isZero();
    }

    @Test
    @DisplayName("카운터가 실제 번호보다 낮으면 500이고 기존 환자는 바뀌지 않으며 로그에 다른 환자 주민번호와 해시가 없다")
    void counterBehindReturnsServerErrorWithoutOverwrite() throws Exception {
        // given
        register(body("기존환자", RRN, 1));
        new JdbcTemplate(dataSource).update("UPDATE patient_number_counter SET current_value = 0");

        // when
        MockHttpServletResponse response = register(body("새환자", OTHER_RRN, 2));

        // then
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(content).doesNotContain("카운터");
        assertNoSecretIn(content, OTHER_RRN);
        renderedLogs().forEach(line -> assertNoSecretIn(line, OTHER_RRN));
        assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT patient_name FROM patient", String.class))
                .isEqualTo("기존환자");
        assertThat(recordedBy()).hasSize(1);
    }

    @Test
    @DisplayName("주민번호 형식이 틀리면 400 VALIDATION_ERROR이고 로그에 입력값이 남지 않는다")
    void malformedRrnReturnsBadRequestWithoutLoggingValue() throws Exception {
        // given
        String malformed = "880202-23456";

        // when
        MockHttpServletResponse response = register(body("형식오류", malformed, 1));

        // then
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 입력값 검증에 실패했습니다. [patientRrn]");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("VALIDATION_ERROR");
        assertThat(renderedLogs()).noneMatch(line -> line.contains(malformed));
        assertThat(patientRows()).isZero();
    }

    @Test
    @DisplayName("등록 권한이 없는 역할은 403이고 환자와 카운터가 바뀌지 않는다")
    void unauthorizedRoleReturnsForbidden() throws Exception {
        // given
        loginAs("GUEST");

        // when
        MockHttpServletResponse response = register(body("권한없음", RRN, 1));

        // then
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                .isEqualTo("본문 없음 권한이 없습니다.");
        assertThat(patientRows()).isZero();
        assertThat(new JdbcTemplate(dataSource).queryForObject(
                "SELECT current_value FROM patient_number_counter", Long.class)).isZero();
    }
}
