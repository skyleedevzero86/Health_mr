package com.sleekydz86.emrclinical;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.domain.patient.backfill.PatientBlindIndexBackfillRunner;
import com.sleekydz86.domain.patient.numbering.PatientNumberCounterStartupCheck;
import jakarta.persistence.EntityManager;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.patient.service.generators.PatientNumberGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientRrnConcurrencyMySqlTest {

    private static final String RRN = "900101-1234567";
    private static final String RRN_DIGITS = "9001011234567";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("patient_rrn")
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
    private PatientService patientService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private BlindIndexService blindIndexService;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("mysqlDataSource")
    private javax.sql.DataSource dataSource;

    @Autowired
    private PatientNumberGenerator patientNumberGenerator;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void startCounter() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
    }

    @AfterEach
    void cleanUp() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
    }

    private PatientRegisterRequest request(int index) {
        return PatientRegisterRequest.of("동시환자" + index, RRN, "M", LocalDate.of(1990, 1, 1),
                "rrn-race-" + index + "@example.com", "010-6000-" + String.format("%04d", index), "N", null);
    }

    private PatientRegisterRequest requestWithOwnRrn(int index) {
        return PatientRegisterRequest.of("각자환자" + index, String.format("900101-1%06d", index), "M",
                LocalDate.of(1990, 1, 1), "own-" + index + "@example.com",
                "010-7000-" + String.format("%04d", index), "N", null);
    }

    private Long counterValue() {
        return new JdbcTemplate(dataSource).queryForObject(
                "SELECT current_value FROM patient_number_counter WHERE counter_name = 'patient'", Long.class);
    }

    private Long patientRows() {
        return new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM patient", Long.class);
    }

    private void setCounter(long value) {
        new JdbcTemplate(dataSource).update(
                "UPDATE patient_number_counter SET current_value = ? WHERE counter_name = 'patient'", value);
    }

    @Test
    @DisplayName("주민번호는 암호문으로 저장되어 원문이 열에 없고 블라인드 인덱스로 하이픈 유무와 관계없이 찾는다")
    void rrnIsStoredEncryptedAndFoundByBlindIndex() {
        // given
        PatientEntity saved = patientService.registerPatient(request(1));

        // when
        String rawColumn = new JdbcTemplate(dataSource).queryForObject(
                "SELECT patient_rrn FROM patient WHERE patient_no = ?", String.class, saved.getPatientNoValue());
        List<PatientEntity> byHyphen = patientRepository.findByRrnHmac(blindIndexService.hmacRrn(RRN));
        List<PatientEntity> byDigits = patientRepository.findByRrnHmac(blindIndexService.hmacRrn(RRN_DIGITS));

        // then
        assertThat(rawColumn).isNotBlank().doesNotContain(RRN).doesNotContain(RRN_DIGITS);
        assertThat(byHyphen).hasSize(1);
        assertThat(byDigits).hasSize(1);
    }

    private static String renderedWithCauses(ILoggingEvent event) {
        StringBuilder text = new StringBuilder(event.getFormattedMessage());
        for (IThrowableProxy cause = event.getThrowableProxy(); cause != null; cause = cause.getCause()) {
            text.append(' ').append(cause.getClassName()).append(' ').append(cause.getMessage());
        }
        return text.toString();
    }

    @Autowired
    private PatientNumberCounterStartupCheck counterStartupCheck;

    private List<ILoggingEvent> captureStartupCheck() {
        Logger checkLogger = (Logger) LoggerFactory.getLogger(PatientNumberCounterStartupCheck.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        checkLogger.addAppender(logs);
        try {
            counterStartupCheck.run(null);
        } finally {
            checkLogger.detachAppender(logs);
        }
        return logs.list;
    }

    @Test
    @DisplayName("카운터 줄이 없는데 이미 있는 주민번호로 등록하면 중복 409가 아니라 카운터 오류로 멈추고 기존 환자는 그대로다")
    void missingCounterWithExistingRrnStopsBeforeDuplicateCheck() {
        // given
        PatientEntity existing = patientService.registerPatient(request(1));
        new JdbcTemplate(dataSource).update("DELETE FROM patient_number_counter");

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(request(2)));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).isNotInstanceOf(DuplicateException.class)
                .hasMessageContaining("카운터가 없어");
        assertThat(patientRows()).isEqualTo(1L);
        assertThat(new JdbcTemplate(dataSource).queryForObject(
                "SELECT patient_name FROM patient WHERE patient_no = ?", String.class, existing.getPatientNoValue()))
                .isEqualTo("동시환자1");
    }

    @Test
    @DisplayName("기동 점검은 카운터 줄이 있고 최대 환자 번호 이상이면 ERROR 없이 정상으로 기록한다")
    void startupCheckPassesWhenCounterIsReady() {
        // given
        patientService.registerPatient(requestWithOwnRrn(1));

        // when
        List<ILoggingEvent> events = captureStartupCheck();

        // then
        assertThat(events).noneMatch(event -> event.getLevel() == ch.qos.logback.classic.Level.ERROR);
        assertThat(events).anyMatch(event -> event.getFormattedMessage().contains("정상"));
    }

    @Test
    @DisplayName("기동 점검은 카운터 줄이 없으면 V23 실행이 필요하다는 ERROR를 남기고 기동을 막지 않는다")
    void startupCheckReportsMissingCounter() {
        // given
        new JdbcTemplate(dataSource).update("DELETE FROM patient_number_counter");

        // when
        List<ILoggingEvent> events = captureStartupCheck();

        // then
        assertThat(events).anyMatch(event -> event.getLevel() == ch.qos.logback.classic.Level.ERROR
                && event.getFormattedMessage().contains("카운터 줄이 없") && event.getFormattedMessage().contains("V23"));
    }

    @Test
    @DisplayName("기동 점검은 카운터가 최대 환자 번호보다 낮으면 ERROR를 남긴다")
    void startupCheckReportsCounterBehindPatients() {
        // given
        patientService.registerPatient(requestWithOwnRrn(1));
        long maxPatientNo = patientService.registerPatient(requestWithOwnRrn(2)).getPatientNoValue();
        setCounter(1);

        // when
        List<ILoggingEvent> events = captureStartupCheck();

        // then
        assertThat(events).anyMatch(event -> event.getLevel() == ch.qos.logback.classic.Level.ERROR
                && event.getFormattedMessage().contains("카운터 1 가 최대 환자 번호 " + maxPatientNo + " 보다 낮아"));
    }

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("백필이 같은 주민번호의 해시를 다시 계산하다 유니크 위반으로 실패해도 로그에 해시와 주민번호가 남지 않는다")
    void backfillFailureLogsWithoutHashOrRrn() {
        // given
        PatientEntity first = patientService.registerPatient(requestWithOwnRrn(1));
        PatientEntity second = patientService.registerPatient(requestWithOwnRrn(2));
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE patient SET patient_rrn = (SELECT rrn FROM (SELECT patient_rrn AS rrn FROM patient WHERE patient_no = ?) AS src) WHERE patient_no = ?",
                first.getPatientNoValue(), second.getPatientNoValue());
        jdbc.update("UPDATE patient SET rrn_hmac = NULL");
        String rrn = requestWithOwnRrn(1).getPatientRrn();
        String hash = blindIndexService.hmacRrn(rrn);
        PatientBlindIndexBackfillRunner runner = new PatientBlindIndexBackfillRunner(
                entityManager, encryptionService, blindIndexService, transactionManager);
        Logger runnerLogger = (Logger) LoggerFactory.getLogger(PatientBlindIndexBackfillRunner.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        runnerLogger.addAppender(logs);

        // when
        try {
            runner.run(null);
        } finally {
            runnerLogger.detachAppender(logs);
        }
        List<String> rendered = logs.list.stream().map(PatientRrnConcurrencyMySqlTest::renderedWithCauses).toList();

        // then
        assertThat(rendered).isNotEmpty();
        assertThat(rendered).anyMatch(line -> line.contains("uk_patient_rrn_hmac") && line.contains("sqlState=23000"));
        assertThat(rendered).noneMatch(line -> line.contains(hash));
        assertThat(rendered).noneMatch(line -> line.contains(rrn) || line.contains(rrn.replace("-", "")));
        assertThat(new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM patient WHERE rrn_hmac IS NOT NULL", Long.class)).isZero();
    }

    @Test
    @DisplayName("카운터가 실제 번호보다 낮아 기본 키가 겹치면 제약 이름과 SQLState와 오류 번호를 로그에 남기고 주민번호 값은 남기지 않는다")
    void primaryKeyCollisionLogsDiagnosticsWithoutValues() {
        // given
        patientService.registerPatient(requestWithOwnRrn(1));
        setCounter(0);
        Logger serviceLogger = (Logger) LoggerFactory.getLogger(PatientService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        serviceLogger.addAppender(logs);
        String rrn = requestWithOwnRrn(2).getPatientRrn();
        String hash = blindIndexService.hmacRrn(rrn);

        // when
        try {
            catchThrowable(() -> patientService.registerPatient(requestWithOwnRrn(2)));
        } finally {
            serviceLogger.detachAppender(logs);
        }
        List<String> rendered = logs.list.stream().map(PatientRrnConcurrencyMySqlTest::renderedWithCauses).toList();

        // then
        assertThat(rendered).hasSize(1);
        assertThat(rendered.get(0)).contains("constraint=patient.PRIMARY").contains("sqlState=23000").contains("vendorCode=1062")
                .doesNotContain(hash).doesNotContain(rrn).doesNotContain(rrn.replace("-", ""));
        assertThat(logs.list.get(0).getThrowableProxy()).isNull();
    }

    @Test
    @DisplayName("같은 주민번호 동시 등록은 카운터 순서에서 사전 조회로 거절되어 DB 제약 위반 로그가 없고 대조용 직접 위반은 수집되며 앱 로거 어디에도 해시와 원문이 없다")
    void sameRrnRaceIsRejectedBeforeReachingUniqueConstraint() throws Exception {
        // given
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        String hash = blindIndexService.hmacRrn(RRN);
        int threads = 8;
        ExecutorService pool = VerifiedTenant.pool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        int raceEvents;

        // when
        try {
            for (int i = 0; i < threads; i++) {
                int index = i;
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        patientService.registerPatient(request(index));
                        return true;
                    } catch (DuplicateException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            for (Future<Boolean> result : results) {
                result.get();
            }
            pool.shutdown();
            raceEvents = logs.list.size();
            catchThrowable(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                    patientRepository.saveAndFlush(entity(8800002L, 3))));
        } finally {
            root.detachAppender(logs);
        }
        List<String> rendered = logs.list.stream().map(PatientRrnConcurrencyMySqlTest::renderedWithCauses).toList();
        List<String> raceLogs = rendered.subList(0, raceEvents);
        List<String> controlLogs = rendered.subList(raceEvents, rendered.size());

        // then
        assertThat(patientRows()).isEqualTo(1L);
        assertThat(controlLogs).anyMatch(line -> line.contains("uk_patient_rrn_hmac"));
        assertThat(raceLogs).noneMatch(line -> line.contains("uk_patient_rrn_hmac"));
        assertThat(raceLogs).noneMatch(line -> line.contains(hash));
        assertThat(rendered).noneMatch(line -> line.contains(RRN) || line.contains(RRN.replace("-", "")));
    }

    @Test
    @DisplayName("같은 주민번호로 8개 스레드가 동시에 등록하면 한 명만 생기고 나머지는 중복으로 거절되며 카운터는 1만 오른다")
    void concurrentRegistrationWithSameRrnCreatesOnePatient() throws Exception {
        // given
        int threads = 8;
        ExecutorService pool = VerifiedTenant.pool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            int index = i;
            results.add(pool.submit(() -> {
                start.await();
                try {
                    patientService.registerPatient(request(index));
                    return true;
                } catch (DuplicateException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                success++;
            }
        }
        pool.shutdown();

        // then
        assertThat(patientRows()).isEqualTo(1L);
        assertThat(success).isEqualTo(1);
        assertThat(counterValue()).isEqualTo(1L);
        assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT patient_no FROM patient", Long.class))
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("서로 다른 환자 8명이 동시에 등록하면 번호 1부터 8까지 빈틈과 겹침 없이 하나씩 받는다")
    void concurrentRegistrationOfDifferentPatientsGetsDistinctContiguousNumbers() throws Exception {
        // given
        int threads = 8;
        ExecutorService pool = VerifiedTenant.pool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            int index = i;
            results.add(pool.submit(() -> {
                start.await();
                return patientService.registerPatient(requestWithOwnRrn(index)).getPatientNoValue();
            }));
        }
        start.countDown();
        Set<Long> numbers = new TreeSet<>();
        for (Future<Long> result : results) {
            numbers.add(result.get());
        }
        pool.shutdown();

        // then
        assertThat(numbers).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
        assertThat(patientRows()).isEqualTo(8L);
        assertThat(counterValue()).isEqualTo(8L);
    }

    @Test
    @DisplayName("가장 큰 번호의 환자를 지운 뒤 등록해도 지운 번호를 다시 주지 않는다")
    void deletedHighestNumberIsNotReused() {
        // given
        patientService.registerPatient(requestWithOwnRrn(1));
        PatientEntity highest = patientService.registerPatient(requestWithOwnRrn(2));
        patientService.deletePatient(highest.getPatientNoValue());

        // when
        PatientEntity next = patientService.registerPatient(requestWithOwnRrn(3));

        // then
        assertThat(highest.getPatientNoValue()).isEqualTo(2L);
        assertThat(next.getPatientNoValue()).isEqualTo(3L);
    }

    @Test
    @DisplayName("카운터 줄이 없으면 번호를 새로 만들지 않고 등록을 멈춘다")
    void missingCounterStopsRegistration() {
        // given
        new JdbcTemplate(dataSource).update("DELETE FROM patient_number_counter");

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(requestWithOwnRrn(1)));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("카운터가 없어");
        assertThat(patientRows()).isZero();
    }

    @Test
    @DisplayName("카운터가 실제 번호보다 낮으면 기존 환자를 덮어쓰지 않고 중복이 아닌 오류로 멈추며 카운터도 되돌아간다")
    void counterBehindExistingNumberNeverOverwrites() {
        // given
        PatientEntity existing = patientService.registerPatient(requestWithOwnRrn(1));
        setCounter(0);

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(requestWithOwnRrn(2)));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).isNotInstanceOf(DuplicateException.class)
                .hasMessageContaining("카운터가 실제 번호와 맞지 않아");
        assertThat(patientRows()).isEqualTo(1L);
        assertThat(new JdbcTemplate(dataSource).queryForObject(
                "SELECT patient_name FROM patient WHERE patient_no = ?", String.class, existing.getPatientNoValue()))
                .isEqualTo("각자환자1");
        assertThat(counterValue()).isZero();
    }

    @Test
    @DisplayName("카운터가 한도 99999999에 닿으면 등록을 멈추고 카운터를 올리지 않는다")
    void counterAtLimitStopsRegistration() {
        // given
        setCounter(99_999_999L);

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(requestWithOwnRrn(1)));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("한도");
        assertThat(patientRows()).isZero();
        assertThat(counterValue()).isEqualTo(99_999_999L);
    }

    @Test
    @DisplayName("사전 조회를 지나친 같은 주민번호는 DB 유니크 위반을 원인 없는 중복 예외로 바꾸고 카운터를 되돌린다")
    void uniqueViolationAfterPreCheckBecomesDuplicateWithoutCause() throws Exception {
        // given
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = VerifiedTenant.pool(2);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            patientRepository.saveAndFlush(entity(8800001L, 1));
            inserted.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        inserted.await();

        // when
        Future<Throwable> registering;
        boolean waitedOnUniqueKey = false;
        try (java.sql.Connection root = java.sql.DriverManager.getConnection(MYSQL.getJdbcUrl(), "root",
                MYSQL.getPassword());
             java.sql.Statement monitor = root.createStatement()) {
            registering = pool.submit(() -> catchThrowable(() -> patientService.registerPatient(request(2))));
            for (int i = 0; i < 100 && !waitedOnUniqueKey; i++) {
                try (java.sql.ResultSet rows = monitor.executeQuery(
                        "SELECT COUNT(*) FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'")) {
                    rows.next();
                    waitedOnUniqueKey = rows.getLong(1) > 0;
                }
                if (!waitedOnUniqueKey) {
                    Thread.sleep(100);
                }
            }
        } finally {
            release.countDown();
        }
        holder.get();
        Throwable thrown = registering.get();
        pool.shutdown();

        // then
        assertThat(waitedOnUniqueKey).isTrue();
        assertThat(thrown).isInstanceOf(DuplicateException.class).hasMessage("이미 등록된 주민등록번호입니다.").hasNoCause();
        assertThat(patientRows()).isEqualTo(1L);
        assertThat(counterValue()).isZero();
    }

    @Test
    @DisplayName("트랜잭션 밖에서 번호를 받으려 하면 거부되고 카운터는 오르지 않는다")
    void generatorRequiresSurroundingTransaction() {
        // given when
        Throwable thrown = catchThrowable(() -> patientNumberGenerator.generate());

        // then
        assertThat(thrown).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(counterValue()).isZero();
    }

    @Test
    @DisplayName("번호가 달라도 같은 주민번호의 환자는 DB가 두 번째 저장을 거부한다")
    void databaseRejectsSameRrnWithDifferentPatientNumbers() {
        // given
        patientRepository.saveAndFlush(entity(8800001L, 1));

        // when then
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> patientRepository.saveAndFlush(entity(8800002L, 2)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private PatientEntity entity(long patientNo, int index) {
        return PatientEntity.builder()
                .patientNo(com.sleekydz86.domain.common.valueobject.PatientNumber.of(patientNo))
                .patientName("스키마환자" + index)
                .patientRrn(com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber.of(RRN))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(com.sleekydz86.domain.common.valueobject.Email.of("schema-" + index + "@example.com"))
                .patientTel(com.sleekydz86.domain.common.valueobject.PhoneNumber.of("010-6100-000" + index))
                .isForeign(false)
                .build();
    }
}
