package com.sleekydz86.app.flow;

import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.medicalfee.api.NonCoveredMedicalFeeApiClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = {EmrApplication.class, ConsistencyMySqlTestSupport.RedisMocks.class},
        properties = {"app.scheduling.enabled=false", "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class ConsistencyMySqlTestSupport {

    static final String HOME = "T001";
    static final String OTHER = "T002";
    private static final long HOLD_MILLIS = 1500;
    private static int sequence = 100;
    boolean secondWaited;
    private static List<String> installedTables;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("qualification.mock-api-url", () -> "http://127.0.0.1:1");
    }

    @TestConfiguration
    static class RedisMocks {
        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return Mockito.mock(RedisConnectionFactory.class);
        }

        @Bean
        StringRedisTemplate stringRedisTemplate() {
            return Mockito.mock(StringRedisTemplate.class, call -> countsLoginAttempt(call)
                    ? Long.valueOf(1) : Mockito.RETURNS_DEFAULTS.answer(call));
        }

        private static boolean countsLoginAttempt(InvocationOnMock call) {
            return call.getMethod().getName().equals("execute") && call.getArguments().length > 1
                    && call.getArgument(1) instanceof List<?> keys && !keys.isEmpty()
                    && String.valueOf(keys.getFirst()).startsWith("failed_attempt:");
        }
    }

    @MockitoBean
    RedisTemplate<String, Object> redisTemplate;
    @MockitoBean
    NonCoveredMedicalFeeApiClient priceClient;
    @MockitoBean
    DocumentObjectStorage documentObjectStorage;

    @Autowired
    PatientService patientService;
    @Autowired
    CheckInService checkInService;
    @Autowired
    TreatmentService treatmentService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    JdbcTemplate jdbc;

    @BeforeAll
    static void createSchemaAndStaff() throws Exception {
        MYSQL.recreateDatabase();
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : MigrationSql.newDatabase()) {
                if (Files.readAllLines(file).stream().anyMatch(line -> !line.isBlank() && !line.startsWith("--"))) {
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
                }
            }
            JdbcTemplate setup = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            installedTables = filledTables(setup);
            seed(setup);
        }
    }

    private static void seed(JdbcTemplate setup) {
            setup.update("INSERT INTO department (department_code, department_name, department_type) VALUES ('INTERNAL', '내과', 'CLINICAL')");
            for (String institution : List.of(HOME, OTHER)) {
                setup.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) VALUES (?, ?, true, ?)",
                        institution, "한빛병원" + institution, institution);
                setup.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                        + "SELECT ?, '정해인', 'unusable', 'DOCTOR', 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'",
                        "doctor-" + institution, institution);
            }
            setup.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                    + "SELECT u.id, i.institution_id, true FROM `user` u JOIN institution i ON i.institution_code = u.intt_cd");
            setup.update("INSERT INTO institution_department (institution_id, department_id, is_active) SELECT i.institution_id, d.id, 1 FROM institution i CROSS JOIN department d");
    }

    private static List<String> filledTables(JdbcTemplate setup) {
        List<String> tables = setup.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'", String.class);
        return setup.queryForList(tables.stream()
                .map(table -> "(SELECT '" + table + "' FROM `" + table + "` LIMIT 1)")
                .collect(Collectors.joining(" UNION ALL ")), String.class);
    }

    private static void startClean() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            JdbcTemplate setup = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            setup.execute("SET FOREIGN_KEY_CHECKS = 0");
            filledTables(setup).stream().filter(table -> !installedTables.contains(table))
                    .forEach(table -> setup.update("DELETE FROM `" + table + "`"));
            setup.execute("SET FOREIGN_KEY_CHECKS = 1");
            seed(setup);
        }
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void enterHome() throws Exception {
        startClean();
        jdbc = new JdbcTemplate(dataSource);
        Mockito.when(redisTemplate.opsForValue()).thenReturn(Mockito.mock(ValueOperations.class));
        enter(HOME);
    }

    @AfterAll
    static void emptyDatabase() throws Exception {
        MYSQL.recreateDatabase();
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    static void enter(String institution) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    Long doctor() {
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, "doctor-" + TenantContext.getTenantId());
    }

    void license(Long userId, String number) {
        jdbc.update("INSERT INTO medical_professional (created_at) VALUES (NOW(6))");
        jdbc.update("INSERT INTO medical_license (professional_id, license_kind, license_number, license_status, verified_at, verified_by, "
                + "created_at, updated_at) SELECT MAX(professional_id), 'DOCTOR', ?, 'VALID', NOW(6), ?, NOW(6), NOW(6) FROM medical_professional",
                number, userId);
        jdbc.update("INSERT INTO professional_account (intt_cd, professional_id, user_id, link_status, active_user, requested_at, "
                + "self_confirmed_at, decided_by, decided_at) SELECT ?, MAX(professional_id), ?, 'APPROVED', ?, NOW(6), NOW(6), ?, NOW(6) "
                + "FROM medical_professional", TenantContext.getTenantId(), userId, userId, userId);
    }

    Long patient() {
        int id = sequence++;
        return patientService.registerPatient(PatientRegisterRequest.of("남도현", String.format("900101-1%06d", id), "M",
                LocalDate.of(1990, 1, 1), "patient" + id + "@example.com", String.format("010-6200-%04d", id), "N", null)).getPatientNoValue();
    }

    Long checkIn(Long patientNo) {
        Long department = jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class);
        return checkInService.createCheckIn(patientNo, doctor(), department).getCheckInId();
    }

    Long treatment(Long patientNo) {
        Long checkInId = checkIn(patientNo);
        checkInService.completeCheckIn(checkInId);
        TreatmentCreateRequest request = new TreatmentCreateRequest();
        request.setTreatmentType(TreatmentType.OUTPATIENT);
        request.setDoctorId(doctor());
        request.setCheckInId(checkInId);
        request.setDepartmentId(jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class));
        return treatmentService.createTreatment(request).getTreatmentId();
    }

    Throwable whileOpen(Runnable first, Runnable second) throws Exception {
        CountDownLatch firstDone = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        secondWaited = false;
        try {
            Future<?> opened = pool.submit(() -> inHome(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                first.run();
                firstDone.countDown();
                await(release);
            })));
            while (!firstDone.await(100, TimeUnit.MILLISECONDS)) {
                if (opened.isDone()) {
                    opened.get();
                }
            }
            Future<Throwable> refused = pool.submit(() -> catchThrowable(() -> inHome(second)));
            try {
                refused.get(HOLD_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException waiting) {
                secondWaited = !refused.isDone();
                assertThat(secondWaited).isTrue();
            }
            release.countDown();
            opened.get(30, TimeUnit.SECONDS);
            return refused.get(30, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    static void inHome(Runnable work) {
        enter(HOME);
        try {
            work.run();
        } finally {
            TenantContext.clear();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("20초 안에 다음 단계로 넘어가지 못했다");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        }
    }
}
