package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.dto.PatientUpdateRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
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
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientPassportEncryptionMySqlTest {

    private static final String PASSPORT = "M12345678";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("passport_enc")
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
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    private BlindIndexService blindIndexService;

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
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
    }

    private PatientRegisterRequest request(int index, String foreign, String passport) {
        return PatientRegisterRequest.of("여권환자" + index, String.format("900101-1%06d", index), "M",
                LocalDate.of(1990, 1, 1), "passport-" + index + "@example.com",
                "010-9000-" + String.format("%04d", index), foreign, passport);
    }

    private Map<String, Object> rawRow(Long patientNo) {
        return jdbc.queryForMap("SELECT patient_passport, passport_enc_version, passport_hmac FROM patient WHERE patient_no = ?",
                patientNo);
    }

    @Test
    @DisplayName("여권번호는 암호문으로 저장되고 같은 문장에서 암호화 형식 1과 평문 기준 해시가 함께 저장된다")
    void passportIsStoredEncryptedWithVersionAndPlainHash() {
        // given
        PatientEntity saved = patientService.registerPatient(request(1, "Y", PASSPORT));

        // when
        Map<String, Object> row = rawRow(saved.getPatientNoValue());

        // then
        String stored = (String) row.get("patient_passport");
        assertThat(stored).isNotBlank().doesNotContain(PASSPORT);
        assertThat(encryptionService.decrypt(stored)).isEqualTo(PASSPORT);
        assertThat(((Number) row.get("passport_enc_version")).intValue()).isEqualTo(1);
        assertThat(row.get("passport_hmac")).isEqualTo(blindIndexService.hmacPassport(PASSPORT));
        assertThat(patientRepository.findByPatientNo(saved.getPatientNoValue()).orElseThrow().getPatientPassport()).isEqualTo(PASSPORT);
    }

    @Test
    @DisplayName("여권번호가 없으면 버전도 비어 있다")
    void noPassportMeansNoVersion() {
        // given
        PatientEntity saved = patientService.registerPatient(request(2, "N", null));

        // when
        Map<String, Object> row = rawRow(saved.getPatientNoValue());

        // then
        assertThat(row.get("patient_passport")).isNull();
        assertThat(row.get("passport_enc_version")).isNull();
        assertThat(row.get("passport_hmac")).isNull();
    }

    @Test
    @DisplayName("환자 정보를 수정해도 여권번호는 이중 암호화되지 않고 버전이 유지된다")
    void updateDoesNotDoubleEncrypt() {
        // given
        PatientEntity saved = patientService.registerPatient(request(3, "Y", PASSPORT));
        Long patientNo = saved.getPatientNoValue();

        // when
        PatientUpdateRequest update = new PatientUpdateRequest();
        ReflectionTestUtils.setField(update, "patientName", "수정된이름");
        patientService.updatePatient(patientNo, update);
        Map<String, Object> row = rawRow(patientNo);

        // then
        String stored = (String) row.get("patient_passport");
        assertThat(encryptionService.decrypt(stored)).isEqualTo(PASSPORT);
        assertThat(((Number) row.get("passport_enc_version")).intValue()).isEqualTo(1);
        assertThat(row.get("passport_hmac")).isEqualTo(blindIndexService.hmacPassport(PASSPORT));
    }

    @Test
    @DisplayName("한 글자 3바이트 문자 50자 여권번호가 열에 들어가고 원문으로 읽힌다")
    void fiftyMultiByteCharactersFitInColumn() {
        // given
        String passport = "가".repeat(50);
        PatientEntity saved = patientService.registerPatient(request(4, "Y", passport));

        // when
        String stored = (String) rawRow(saved.getPatientNoValue()).get("patient_passport");

        // then
        assertThat(stored.length()).isLessThanOrEqualTo(240);
        assertThat(patientRepository.findByPatientNo(saved.getPatientNoValue()).orElseThrow().getPatientPassport()).isEqualTo(passport);
    }

    @Test
    @DisplayName("입력 검사는 자바 길이 50은 통과시키고 51은 거절한다")
    void requestValidationKeepsFiftyCharacterLimit() {
        // given
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        // when
        int fifty = validator.validate(request(5, "Y", "A".repeat(50))).size();
        int fiftyOne = validator.validate(request(5, "Y", "A".repeat(51))).size();

        // then
        assertThat(fifty).isZero();
        assertThat(fiftyOne).isEqualTo(1);
    }

    @Test
    @DisplayName("버전 1인데 암호문이 손상된 행은 읽으면 실패하고 원본은 그대로다")
    void damagedCiphertextFailsToReadAndStaysUntouched() {
        // given
        PatientEntity saved = patientService.registerPatient(request(6, "Y", PASSPORT));
        Long patientNo = saved.getPatientNoValue();
        jdbc.update("UPDATE patient SET patient_passport = ? WHERE patient_no = ?", "손상된-암호문", patientNo);

        // when
        Throwable thrown = catchThrowable(() -> patientRepository.findByPatientNo(saved.getPatientNoValue()).orElseThrow().getPatientPassport());

        // then
        assertThat(thrown).isNotNull();
        assertThat(rawRow(patientNo).get("patient_passport")).isEqualTo("손상된-암호문");
    }

    @Test
    @DisplayName("버전이 비어 있는 옛 평문 여권은 일반 조회로 읽으면 실패하고 값이 바뀌지 않는다")
    void legacyPlaintextFailsToReadThroughJpa() {
        // given
        PatientEntity saved = patientService.registerPatient(request(7, "Y", PASSPORT));
        Long patientNo = saved.getPatientNoValue();
        jdbc.update("UPDATE patient SET patient_passport = ?, passport_enc_version = NULL WHERE patient_no = ?", PASSPORT, patientNo);

        // when
        Throwable thrown = catchThrowable(() -> patientRepository.findByPatientNo(saved.getPatientNoValue()).orElseThrow().getPatientPassport());

        // then
        assertThat(thrown).isNotNull();
        assertThat(rawRow(patientNo).get("patient_passport")).isEqualTo(PASSPORT);
    }

    @Test
    @DisplayName("같은 여권번호의 중복 등록은 해시 사전 조회로 거절된다")
    void duplicatePassportIsStillRejected() {
        // given
        patientService.registerPatient(request(8, "Y", PASSPORT));

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(request(9, "Y", PASSPORT)));

        // then
        assertThat(thrown).hasMessageContaining("여권");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM patient", Long.class)).isEqualTo(1L);
    }

    @Test
    @DisplayName("이름 검색 목록에 여권 암호문이 손상된 환자가 한 명이라도 있으면 목록 전체가 실패하고 암호문을 돌려주지 않는다")
    void damagedPassportFailsWholeNameSearchList() {
        // given
        Long healthy = patientService.registerPatient(request(10, "Y", "M10000001")).getPatientNoValue();
        Long damaged = patientService.registerPatient(request(11, "Y", "M10000002")).getPatientNoValue();
        jdbc.update("UPDATE patient SET patient_passport = ? WHERE patient_no = ?", "손상된-암호문", damaged);

        // when
        Throwable listRead = catchThrowable(() -> patientRepository.findByPatientNameContaining("여권환자1")
                .forEach(PatientEntity::getPatientPassport));
        String healthyPassport = patientRepository.findByPatientNo(healthy).orElseThrow().getPatientPassport();

        // then
        assertThat(listRead).isNotNull();
        assertThat(healthyPassport).isEqualTo("M10000001");
        assertThat(rawRow(damaged).get("patient_passport")).isEqualTo("손상된-암호문");
    }

    @Test
    @DisplayName("외국인 표시를 끄면 여권번호와 함께 암호화 버전도 비워진다")
    void clearingPassportClearsVersion() {
        // given
        Long patientNo = patientService.registerPatient(request(12, "Y", PASSPORT)).getPatientNoValue();

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                patientRepository.findByPatientNo(patientNo).orElseThrow().setForeign(false));
        Map<String, Object> row = rawRow(patientNo);

        // then
        assertThat(row.get("patient_passport")).isNull();
        assertThat(row.get("passport_enc_version")).isNull();
    }
}
