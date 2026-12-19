package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.passport.PassportMigrationResult;
import com.sleekydz86.domain.patient.passport.PassportMigrationResult.Outcome;
import com.sleekydz86.domain.patient.passport.PatientPassportEncryptionMigrationRunner;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class, properties = {
        "patient.passport-encryption.migrate=true",
        "app.scheduling.enabled=false",
        "patient.passport-encryption.backup-confirmed=true",
        "patient.passport-encryption.exit-after-migration=false",
        "patient.passport-encryption.batch-size=2"
})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientPassportMigrationRunnerMySqlTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("passport_runner")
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
    private PatientPassportEncryptionMigrationRunner runner;

    @Autowired
    private PatientService patientService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    private BlindIndexService blindIndexService;

    @Autowired
    private KeyIntegrityGuard guard;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private org.springframework.core.env.Environment environment;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
    }

    @AfterEach
    void cleanUp() {
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.VERIFIED);
        dropTriggers();
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
    }

    private Long register(int index, String passport) {
        return patientService.registerPatient(PatientRegisterRequest.of("이관환자" + index,
                String.format("900101-1%06d", index), "M", LocalDate.of(1990, 1, 1), "migrate-" + index + "@example.com",
                "010-5000-" + String.format("%04d", index), "Y", passport)).getPatientNoValue();
    }

    private Long legacy(int index, String plain) {
        Long patientNo = register(index, plain);
        jdbc.update("UPDATE patient SET patient_passport = ?, passport_enc_version = NULL WHERE patient_no = ?", plain, patientNo);
        return patientNo;
    }

    private Map<String, Object> raw(Long patientNo) {
        return jdbc.queryForMap("SELECT patient_passport, passport_enc_version, passport_hmac FROM patient WHERE patient_no = ?",
                patientNo);
    }

    private void rootExecute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void dropTriggers() {
        for (String name : List.of("synthetic_hash_break", "synthetic_hash_clear", "synthetic_batch_failure")) {
            try {
                rootExecute("DROP TRIGGER IF EXISTS " + name);
            } catch (SQLException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }

    private PatientPassportEncryptionMigrationRunner runnerWith(boolean backupConfirmed) {
        return new PatientPassportEncryptionMigrationRunner(entityManager, encryptionService, blindIndexService, guard,
                transactionManager, applicationContext, environment, backupConfirmed, false, 2);
    }

    @Test
    @DisplayName("옛 평문 여권을 모두 암호화하고 버전을 1로 채우며 해시는 그대로다")
    void encryptsAllLegacyPlaintext() {
        // given
        List<Long> patients = List.of(legacy(1, "M1111"), legacy(2, "M2222"), legacy(3, "M3333"), legacy(4, "M4444"), legacy(5, "M5555"));
        String hashBefore = (String) raw(patients.get(0)).get("passport_hmac");

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(result.migrated()).isEqualTo(5L);
        assertThat(result.remainingPlaintext()).isZero();
        assertThat(result.hashMismatchAfter()).isZero();
        for (int i = 0; i < patients.size(); i++) {
            Map<String, Object> row = raw(patients.get(i));
            String plain = "M" + (i + 1) + (i + 1) + (i + 1) + (i + 1);
            assertThat(row.get("patient_passport")).isNotEqualTo(plain);
            assertThat(encryptionService.decrypt((String) row.get("patient_passport"))).isEqualTo(plain);
            assertThat(((Number) row.get("passport_enc_version")).intValue()).isEqualTo(1);
        }
        assertThat(raw(patients.get(0)).get("passport_hmac")).isEqualTo(hashBefore);
        assertThat(patientRepository.findByPatientNo(patients.get(0)).orElseThrow().getPatientPassport()).isEqualTo("M1111");
    }

    @Test
    @DisplayName("두 번째 실행은 아무 행도 바꾸지 않고 암호문 값도 그대로다")
    void rerunChangesNothing() {
        // given
        Long first = legacy(1, "M1111");
        runner.migrate();
        Object cipherAfterFirst = raw(first).get("patient_passport");

        // when
        PassportMigrationResult second = runner.migrate();

        // then
        assertThat(second.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(second.migrated()).isZero();
        assertThat(second.alreadyEncrypted()).isEqualTo(1L);
        assertThat(raw(first).get("patient_passport")).isEqualTo(cipherAfterFirst);
    }

    @Test
    @DisplayName("앱이 새로 등록한 암호문은 평문으로 오인되지 않고 그대로 남는다")
    void newlyRegisteredCiphertextIsNotTreatedAsPlaintext() {
        // given
        Long legacyPatient = legacy(1, "M1111");
        Long fresh = register(2, "M2222");
        Object freshCipher = raw(fresh).get("patient_passport");

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(result.migrated()).isEqualTo(1L);
        assertThat(result.alreadyEncrypted()).isEqualTo(1L);
        assertThat(raw(fresh).get("patient_passport")).isEqualTo(freshCipher);
        assertThat(raw(legacyPatient).get("passport_enc_version")).isNotNull();
    }

    @Test
    @DisplayName("버전 1인데 암호문이 손상된 행이 있으면 사전 검사에서 멈추고 다른 평문 행도 바꾸지 않는다")
    void damagedCiphertextStopsBeforeAnyWrite() {
        // given
        Long plain = legacy(1, "M1111");
        Long damaged = register(2, "M2222");
        jdbc.update("UPDATE patient SET patient_passport = '손상된-암호문' WHERE patient_no = ?", damaged);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.damaged()).isEqualTo(1L);
        assertThat(result.migrated()).isZero();
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
        assertThat(raw(plain).get("passport_enc_version")).isNull();
        assertThat(raw(damaged).get("patient_passport")).isEqualTo("손상된-암호문");
    }

    @Test
    @DisplayName("지원하지 않는 버전이 있으면 사전 검사에서 멈추고 아무것도 바꾸지 않는다")
    void unsupportedVersionStopsBeforeAnyWrite() {
        // given
        Long plain = legacy(1, "M1111");
        Long future = register(2, "M2222");
        jdbc.update("UPDATE patient SET passport_enc_version = 2 WHERE patient_no = ?", future);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.unsupportedVersion()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("여권이 없는데 버전이 있는 모순 행이 있으면 사전 검사에서 멈춘다")
    void contradictionStopsBeforeAnyWrite() {
        // given
        Long plain = legacy(1, "M1111");
        Long contradiction = register(2, "M2222");
        jdbc.update("UPDATE patient SET patient_passport = NULL WHERE patient_no = ?", contradiction);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.contradictions()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("버전이 비어 있는데 지금 키로 복호화되는 값은 예상 밖 상태로 보고 멈춘다")
    void decryptableValueWithoutVersionStopsMigration() {
        // given
        Long plain = legacy(1, "M1111");
        Long suspicious = legacy(2, "M2222");
        jdbc.update("UPDATE patient SET patient_passport = ? WHERE patient_no = ?", encryptionService.encrypt("X9"), suspicious);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.unexpectedCiphertext()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
        assertThat(raw(plain).get("passport_enc_version")).isNull();
    }

    @Test
    @DisplayName("버전이 비어 있고 긴 Base64 모양인 값은 평문으로 보지 않고 멈춘다")
    void longBase64LookingValueStopsMigration() {
        // given
        Long plain = legacy(1, "M1111");
        legacy(2, "A".repeat(44));

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.unexpectedCiphertext()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("제어 문자가 섞인 평문은 규칙 위반으로 보고 멈춘다")
    void controlCharacterPlaintextStopsMigration() {
        // given
        Long plain = legacy(1, "M1111");
        legacy(2, "AB\u0001CD");

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.invalidPlaintext()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("주민번호 암호문이 손상된 환자가 있으면 데이터 건전성 검사에서 멈추고 여권을 바꾸지 않는다")
    void unhealthyPersonalDataStopsMigration() {
        // given
        Long plain = legacy(1, "M1111");
        Long other = legacy(2, "M2222");
        jdbc.update("UPDATE patient SET patient_rrn = '손상' WHERE patient_no = ?", other);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.unhealthyPersonalData()).isEqualTo(1L);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("키 검증이 정상이 아니면 시작하지 않고 아무것도 바꾸지 않는다")
    void keyVerificationFailureStopsBeforeStart() {
        // given
        Long plain = legacy(1, "M1111");
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.BOTH_KEYS_MISMATCH);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED_KEYS_NOT_VERIFIED);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("백업 확인 설정이 없으면 시작하지 않고 아무것도 바꾸지 않는다")
    void missingBackupConfirmationStopsBeforeStart() {
        // given
        Long plain = legacy(1, "M1111");

        // when
        PassportMigrationResult result = runnerWith(false).migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED_BACKUP_NOT_CONFIRMED);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("스케줄러가 켜져 있으면 이관을 시작하지 않고 아무것도 바꾸지 않는다")
    void enabledSchedulingStopsBeforeStart() {
        // given
        Long plain = legacy(1, "M1111");
        org.springframework.mock.env.MockEnvironment schedulingOn = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.scheduling.enabled", "true");
        PatientPassportEncryptionMigrationRunner schedulingRunner = new PatientPassportEncryptionMigrationRunner(
                entityManager, encryptionService, blindIndexService, guard, transactionManager, applicationContext,
                schedulingOn, true, false, 2);

        // when
        PassportMigrationResult result = schedulingRunner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED_SCHEDULING_ENABLED);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
        assertThat(raw(plain).get("passport_enc_version")).isNull();
    }

    @Test
    @DisplayName("스케줄러 설정이 아예 없으면 기본이 켜짐이라 이관을 시작하지 않는다")
    void missingSchedulingPropertyStopsBeforeStart() {
        // given
        Long plain = legacy(1, "M1111");
        PatientPassportEncryptionMigrationRunner noPropertyRunner = new PatientPassportEncryptionMigrationRunner(
                entityManager, encryptionService, blindIndexService, guard, transactionManager, applicationContext,
                new org.springframework.mock.env.MockEnvironment(), true, false, 2);

        // when
        PassportMigrationResult result = noPropertyRunner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED_SCHEDULING_ENABLED);
        assertThat(raw(plain).get("passport_enc_version")).isNull();
    }

    @Test
    @DisplayName("여권 열이 500자 미만이면 시작하지 않는다")
    void narrowColumnStopsBeforeStart() {
        // given
        Long plain = legacy(1, "M1111");
        jdbc.execute("ALTER TABLE patient MODIFY COLUMN patient_passport VARCHAR(100) NULL");

        // when
        PassportMigrationResult result;
        try {
            result = runner.migrate();
        } finally {
            jdbc.execute("ALTER TABLE patient MODIFY COLUMN patient_passport VARCHAR(500) NULL");
        }

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.NOT_STARTED_SCHEMA_NOT_READY);
        assertThat(raw(plain).get("patient_passport")).isEqualTo("M1111");
    }

    @Test
    @DisplayName("읽은 뒤 값이 바뀐 행은 조건부 갱신으로 덮어쓰지 않는다")
    void changedRowIsNotOverwritten() {
        // given
        Long patientNo = legacy(1, "M1111");
        jdbc.update("UPDATE patient SET patient_passport = 'M9999' WHERE patient_no = ?", patientNo);

        // when
        Integer updated = new TransactionTemplate(transactionManager).execute(status ->
                ReflectionTestUtils.invokeMethod(runner, "encryptRow", patientNo, "M1111"));

        // then
        assertThat(updated).isZero();
        assertThat(raw(patientNo).get("patient_passport")).isEqualTo("M9999");
        assertThat(raw(patientNo).get("passport_enc_version")).isNull();
    }

    @Test
    @DisplayName("평문 여권의 해시가 원문 해시와 다르면 사전 검사에서 멈추고 해시를 고치지 않는다")
    void plaintextHashMismatchStopsBeforeAnyWrite() {
        // given
        Long first = legacy(1, "M1111");
        Long tampered = legacy(2, "M2222");
        jdbc.update("UPDATE patient SET passport_hmac = REPEAT('a', 64) WHERE patient_no = ?", tampered);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.hashMismatchBefore()).isEqualTo(1L);
        assertThat(raw(first).get("patient_passport")).isEqualTo("M1111");
        assertThat(raw(tampered).get("passport_hmac")).isEqualTo("a".repeat(64));
    }

    @Test
    @DisplayName("여권이 있는데 해시가 비어 있으면 사전 검사에서 멈춘다")
    void plaintextHashMissingStopsBeforeAnyWrite() {
        // given
        Long first = legacy(1, "M1111");
        Long missing = legacy(2, "M2222");
        jdbc.update("UPDATE patient SET passport_hmac = NULL WHERE patient_no = ?", missing);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.PRECHECK_FAILED);
        assertThat(result.hashMissingBefore()).isEqualTo(1L);
        assertThat(raw(first).get("patient_passport")).isEqualTo("M1111");
        assertThat(raw(missing).get("passport_hmac")).isNull();
    }

    @Test
    @DisplayName("이관 중 해시가 어긋나면 사후 검사가 실패로 끝나고 해시를 다시 계산해 고치지 않는다")
    void hashMismatchAfterMigrationFailsVerification() throws SQLException {
        // given
        legacy(1, "M1111");
        Long target = legacy(2, "M2222");
        rootExecute("CREATE TRIGGER synthetic_hash_break BEFORE UPDATE ON patient FOR EACH ROW BEGIN "
                + "IF NEW.patient_no = " + target + " AND NEW.passport_enc_version = 1 THEN "
                + "SET NEW.passport_hmac = REPEAT('f', 64); END IF; END");

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.VERIFICATION_FAILED);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.hashMismatchAfter()).isEqualTo(1L);
        assertThat(raw(target).get("passport_hmac")).isEqualTo("f".repeat(64));
    }

    @Test
    @DisplayName("이관 중 여권 해시가 비면 사후 검사가 실패로 끝난다")
    void hashMissingAfterMigrationFailsVerification() throws SQLException {
        // given
        Long target = legacy(1, "M1111");
        rootExecute("CREATE TRIGGER synthetic_hash_clear BEFORE UPDATE ON patient FOR EACH ROW BEGIN "
                + "IF NEW.patient_no = " + target + " AND NEW.passport_enc_version = 1 THEN "
                + "SET NEW.passport_hmac = NULL; END IF; END");

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.VERIFICATION_FAILED);
        assertThat(result.hashMissingAfter()).isEqualTo(1L);
    }

    @Test
    @DisplayName("묶음 처리 중 실패하면 그 묶음만 되돌려지고 앞선 묶음은 남으며 다시 실행하면 끝까지 이관된다")
    void failedBatchRollsBackAndRerunCompletes() throws SQLException {
        // given
        List<Long> patients = List.of(legacy(1, "M1111"), legacy(2, "M2222"), legacy(3, "M3333"),
                legacy(4, "M4444"), legacy(5, "M5555"));
        rootExecute("CREATE TRIGGER synthetic_batch_failure BEFORE UPDATE ON patient FOR EACH ROW BEGIN "
                + "IF NEW.patient_no = " + patients.get(3) + " THEN "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'synthetic batch failure'; END IF; END");

        // when
        PassportMigrationResult failed = runner.migrate();
        dropTriggers();
        PassportMigrationResult rerun = runner.migrate();

        // then
        assertThat(failed.outcome()).isEqualTo(Outcome.BATCH_FAILED);
        assertThat(failed.migrated()).isEqualTo(2L);
        assertThat(rerun.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(rerun.alreadyEncrypted()).isEqualTo(2L);
        assertThat(rerun.migrated()).isEqualTo(3L);
        for (int i = 0; i < patients.size(); i++) {
            String expected = "M" + String.valueOf(i + 1).repeat(4);
            assertThat(encryptionService.decrypt((String) raw(patients.get(i)).get("patient_passport"))).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("묶음 실패 직후 실패한 묶음의 행은 평문 그대로이고 버전도 비어 있다")
    void failedBatchLeavesItsRowsUntouched() throws SQLException {
        // given
        List<Long> patients = List.of(legacy(1, "M1111"), legacy(2, "M2222"), legacy(3, "M3333"), legacy(4, "M4444"));
        rootExecute("CREATE TRIGGER synthetic_batch_failure BEFORE UPDATE ON patient FOR EACH ROW BEGIN "
                + "IF NEW.patient_no = " + patients.get(3) + " THEN "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'synthetic batch failure'; END IF; END");

        // when
        PassportMigrationResult failed = runner.migrate();

        // then
        assertThat(failed.outcome()).isEqualTo(Outcome.BATCH_FAILED);
        assertThat(raw(patients.get(0)).get("passport_enc_version")).isNotNull();
        assertThat(raw(patients.get(1)).get("passport_enc_version")).isNotNull();
        assertThat(raw(patients.get(2)).get("patient_passport")).isEqualTo("M3333");
        assertThat(raw(patients.get(2)).get("passport_enc_version")).isNull();
        assertThat(raw(patients.get(3)).get("patient_passport")).isEqualTo("M4444");
        assertThat(raw(patients.get(3)).get("passport_enc_version")).isNull();
    }

    @Test
    @DisplayName("이관이 실패하면 실행기는 예외로 기동을 멈춰 서비스가 이어지지 않는다")
    void failedMigrationStopsStartup() {
        // given
        legacy(1, "M1111");
        Long damaged = register(2, "M2222");
        jdbc.update("UPDATE patient SET patient_passport = '손상된-암호문' WHERE patient_no = ?", damaged);

        // when
        Throwable thrown = catchThrowable(() -> runner.run(null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("PRECHECK_FAILED");
    }

    @Test
    @DisplayName("이관이 성공하면 실행기는 예외 없이 끝난다")
    void successfulMigrationDoesNotStopStartup() {
        // given
        Long patientNo = legacy(1, "M1111");

        // when
        Throwable thrown = catchThrowable(() -> runner.run(null));

        // then
        assertThat(thrown).isNull();
        assertThat(raw(patientNo).get("passport_enc_version")).isNotNull();
    }

    @Test
    @DisplayName("여권이 없는 환자만 있으면 바꿀 것이 없이 정상 종료한다")
    void noPassportRowsAreIgnored() {
        // given
        register(1, null);

        // when
        PassportMigrationResult result = runner.migrate();

        // then
        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(result.plaintextFound()).isZero();
        assertThat(result.migrated()).isZero();
    }
}
