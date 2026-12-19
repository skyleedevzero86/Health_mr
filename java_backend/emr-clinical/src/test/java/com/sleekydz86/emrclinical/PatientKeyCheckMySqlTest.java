package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.KeyCheckCodec;
import com.sleekydz86.core.security.keycheck.EncryptedColumn;
import com.sleekydz86.core.security.keycheck.EncryptionKeyCheckRepository;
import com.sleekydz86.core.security.keycheck.KeyCheckDataProbe;
import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import com.sleekydz86.core.security.keycheck.KeyIntegrityVerifier;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientKeyCheckMySqlTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("key_check")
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
    private EncryptionKeyCheckRepository keyCheckRepository;

    @Autowired
    private KeyCheckDataProbe probe;

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    private KeyCheckCodec codec;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private KeyIntegrityGuard guard;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private String savedEncryptedLabel;
    private String savedLabelHmac;

    @BeforeEach
    void seed() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        savedEncryptedLabel = jdbc.queryForObject(
                "SELECT encrypted_label FROM encryption_key_check WHERE check_name = 'default'", String.class);
        savedLabelHmac = jdbc.queryForObject(
                "SELECT label_hmac FROM encryption_key_check WHERE check_name = 'default'", String.class);
    }

    @AfterEach
    void restore() {
        setState(KeyIntegrityState.VERIFIED);
        userRepository.deleteAll();
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("DELETE FROM encryption_key_check");
        jdbc.update("INSERT INTO encryption_key_check (check_name, encrypted_label, label_hmac, created_at) "
                + "VALUES ('default', ?, ?, NOW(6))", savedEncryptedLabel, savedLabelHmac);
    }

    private PatientRegisterRequest request(int index) {
        return PatientRegisterRequest.of("키확인환자" + index, String.format("900101-1%06d", index), "M",
                LocalDate.of(1990, 1, 1), "key-check-" + index + "@example.com",
                "010-8000-" + String.format("%04d", index), "N", null);
    }

    private KeyIntegrityVerifier verifier(boolean initializeExisting) {
        return new KeyIntegrityVerifier(keyCheckRepository, probe, codec, guard, initializeExisting);
    }

    private void setState(KeyIntegrityState state) {
        ReflectionTestUtils.invokeMethod(guard, "update", state);
    }

    private UserEntity saveUser(int index) {
        return userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.STAFF)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("keyuser" + index))
                .password(Password.fromEncrypted("encoded-password"))
                .name("staff-" + index)
                .gender(Gender.MALE)
                .email(Email.of("keyuser" + index + "@example.com"))
                .telNum(PhoneNumber.of("010-7300-" + String.format("%04d", index)))
                .build());
    }

    private EncryptedColumn userEmailColumn() {
        return probe.encryptedColumns().stream()
                .filter(column -> !column.table().equalsIgnoreCase("patient") && column.column().equalsIgnoreCase("email"))
                .findFirst()
                .orElseThrow();
    }

    private long keyCheckRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM encryption_key_check", Long.class);
    }

    private boolean hasKeyIntegrityCause(Throwable thrown) {
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            if (cause instanceof KeyIntegrityException) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("새 DB에서 앱이 기동되면 키 확인 행이 한 줄 만들어지고 정상 상태다")
    void startupCreatesRowOnNewDatabase() {
        // given
        long rows = keyCheckRows();

        // when
        KeyIntegrityState state = verifier(false).verify();

        // then
        assertThat(rows).isEqualTo(1L);
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(savedEncryptedLabel).doesNotContain(KeyCheckCodec.LABEL);
    }

    @Test
    @DisplayName("키 확인 행은 삽입 전용이라 같은 이름으로 다시 넣으면 실패하고 기존 값은 그대로다")
    void insertNeverOverwritesExistingRow() {
        // given
        String before = savedEncryptedLabel;

        // when
        Throwable thrown = catchThrowable(() -> keyCheckRepository.insertNew("default", "다른-값", "다른-해시"));

        // then
        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT encrypted_label FROM encryption_key_check WHERE check_name = 'default'",
                String.class)).isEqualTo(before);
        assertThat(keyCheckRows()).isEqualTo(1L);
    }

    @Test
    @DisplayName("기존 환자가 있는데 키 확인 행이 사라지면 자동으로 다시 만들지 않고 차단 상태가 된다")
    void missingRowWithExistingPatientsIsNotRecreated() {
        // given
        patientService.registerPatient(request(1));
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isZero();
    }

    @Test
    @DisplayName("명시 설정으로 기존 암호문과 해시를 검증한 뒤에만 키 확인 행을 만든다")
    void explicitInitializationVerifiesExistingData() {
        // given
        patientService.registerPatient(request(1));
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(keyCheckRows()).isEqualTo(1L);
    }

    @Test
    @DisplayName("기존 환자의 해시가 맞지 않으면 명시 설정이 있어도 키 확인 행을 만들지 않는다")
    void explicitInitializationRefusesTamperedHash() {
        // given
        patientService.registerPatient(request(1));
        jdbc.update("UPDATE patient SET rrn_hmac = REPEAT('0', 64)");
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isZero();
    }

    @Test
    @DisplayName("키 검증이 실패한 상태에서는 환자 등록이 차단되고 환자 행이 늘지 않는다")
    void registrationIsBlockedWhenKeysFailVerification() {
        // given
        setState(KeyIntegrityState.BOTH_KEYS_MISMATCH);

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(request(2)));

        // then
        assertThat(hasKeyIntegrityCause(thrown)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM patient", Long.class)).isZero();
    }

    @Test
    @DisplayName("키 검증이 실패한 상태에서 환자를 읽으면 암호문을 평문처럼 돌려주지 않고 실패한다")
    void readingIsBlockedWhenKeysFailVerification() {
        // given
        Long patientNo = patientService.registerPatient(request(3)).getPatientNoValue();
        setState(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);

        // when
        Throwable thrown = catchThrowable(() -> patientRepository.findAll().forEach(patient -> patient.getPatientRrnValue()));

        // then
        assertThat(hasKeyIntegrityCause(thrown)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM patient WHERE patient_no = ?", Long.class, patientNo))
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("암호화 열 목록은 환자뿐 아니라 사용자 표의 이메일과 전화 열도 포함한다")
    void encryptedColumnsIncludeNonPatientTables() {
        // given
        // when
        List<EncryptedColumn> columns = probe.encryptedColumns();

        // then
        assertThat(columns).extracting(EncryptedColumn::column)
                .contains("patient_rrn", "patient_tel", "patient_email", "patient_passport", "email", "tel_num");
        assertThat(columns).allSatisfy(column -> assertThat(column.idColumn()).isNotBlank());
    }

    @Test
    @DisplayName("환자는 없고 사용자만 있는 DB에서 확인 행이 없으면 새 DB로 보지 않고 행을 만들지 않는다")
    void usersOnlyDatabaseIsNotTreatedAsNew() {
        // given
        saveUser(1);
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        boolean hasData = probe.hasEncryptedPersonalData();
        KeyIntegrityState state = verifier(false).verify();

        // then
        assertThat(hasData).isTrue();
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isZero();
    }

    @Test
    @DisplayName("사용자만 있는 DB는 해시로 검증할 행이 없어 명시 설정이 있어도 확인 행을 만들지 않는다")
    void usersOnlyDatabaseRefusesExplicitInitialization() {
        // given
        saveUser(2);
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isZero();
    }

    @Test
    @DisplayName("명시 초기화 때 사용자 이메일이 다른 키의 암호문이면 환자 해시가 맞아도 확인 행을 만들지 않는다")
    void explicitInitializationRefusesForeignCiphertextInUsers() {
        // given
        patientService.registerPatient(request(4));
        UserEntity user = saveUser(3);
        EncryptedColumn column = userEmailColumn();
        EncryptionService otherKey = new EncryptionService();
        ReflectionTestUtils.setField(otherKey, "secretKeyString", EncryptionService.generateSecretKey());
        jdbc.update("UPDATE " + column.table() + " SET " + column.column() + " = ? WHERE " + column.idColumn() + " = ?",
                otherKey.encrypt("other@example.com"), user.getId());
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isZero();
    }

    @Test
    @DisplayName("명시 초기화 때 환자와 사용자 암호문이 모두 복호화되고 해시가 맞으면 확인 행을 만든다")
    void explicitInitializationSucceedsWithUsersAndPatients() {
        // given
        patientService.registerPatient(request(5));
        saveUser(4);
        jdbc.update("DELETE FROM encryption_key_check");

        // when
        KeyIntegrityState state = verifier(true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(keyCheckRows()).isEqualTo(1L);
    }
}
