package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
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
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Testcontainers(disabledWithoutDocker = true)
class KeyIntegrityStartupMySqlTest {

    private static final String DATABASE = "key_startup";
    private static final String OTHER_HMAC_KEY = "synthetic-other-hmac-key-for-startup-test";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName(DATABASE)
            .withUsername("test")
            .withPassword("test");

    private BlindIndexService savedBlindIndex;
    private ApplicationContext savedEncryptedConverterContext;
    private ApplicationContext savedPassportConverterContext;

    @BeforeEach
    void resetDatabase() throws SQLException {
        savedBlindIndex = (BlindIndexService) ReflectionTestUtils.getField(BlindIndexService.class, "instance");
        savedEncryptedConverterContext = (ApplicationContext) ReflectionTestUtils.getField(
                EncryptedStringConverter.class, "applicationContext");
        savedPassportConverterContext = (ApplicationContext) ReflectionTestUtils.getField(
                PassportEncryptedConverter.class, "applicationContext");
        rootExecute("DROP DATABASE IF EXISTS " + DATABASE);
        rootExecute("CREATE DATABASE " + DATABASE);
        rootExecute("GRANT ALL PRIVILEGES ON " + DATABASE + ".* TO 'test'@'%'");
    }

    @AfterEach
    void restoreStaticReferences() {
        ReflectionTestUtils.setField(BlindIndexService.class, "instance", savedBlindIndex);
        ReflectionTestUtils.setField(EncryptedStringConverter.class, "applicationContext", savedEncryptedConverterContext);
        ReflectionTestUtils.setField(PassportEncryptedConverter.class, "applicationContext", savedPassportConverterContext);
    }

    private String serverUrl() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MySQLContainer.MYSQL_PORT) + "/";
    }

    private void rootExecute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(serverUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<Map<String, String>> keyCheckRows() throws SQLException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(serverUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT check_name, encrypted_label, label_hmac FROM " + DATABASE + ".encryption_key_check")) {
            while (result.next()) {
                rows.add(Map.of("name", result.getString(1), "label", result.getString(2), "hmac", result.getString(3)));
            }
        }
        return rows;
    }

    private ConfigurableApplicationContext start(String... overrides) {
        List<String> all = new ArrayList<>(List.of("--app.scheduling.enabled=false"));
        all.addAll(List.of(overrides));
        return startWithoutSchedulingDefault(all.toArray(String[]::new));
    }

    private ConfigurableApplicationContext startWithoutSchedulingDefault(String... overrides) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.profiles.active=test",
                "--spring.datasource.mysql.url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.mysql.jdbc-url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.mysql.username=" + MYSQL.getUsername(),
                "--spring.datasource.mysql.password=" + MYSQL.getPassword(),
                "--spring.datasource.mysql.driver-class-name=" + MYSQL.getDriverClassName(),
                "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MySQLDialect",
                "--spring.jpa.hibernate.ddl-auto=update",
                "--server.port=0"));
        args.addAll(List.of(overrides));
        return new SpringApplicationBuilder(EmrClinicalApplicationTests.TestApp.class).run(args.toArray(String[]::new));
    }

    private KeyIntegrityState failedState(Throwable thrown) {
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            if (cause instanceof KeyIntegrityException exception) {
                return exception.getState();
            }
        }
        return null;
    }

    private void seedPatientAndUser() {
        try (ConfigurableApplicationContext context = start()) {
            org.springframework.jdbc.core.JdbcTemplate jdbc = new org.springframework.jdbc.core.JdbcTemplate(
                    context.getBean("mysqlDataSource", javax.sql.DataSource.class));
            jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
            context.getBean(PatientService.class).registerPatient(PatientRegisterRequest.of("기동환자", "900101-1000001", "M",
                    LocalDate.of(1990, 1, 1), "startup@example.com", "010-6100-0001", "N", null));
            saveUser(context, 1);
        }
    }

    private void seedForeignPatient(String passport) {
        try (ConfigurableApplicationContext context = start()) {
            org.springframework.jdbc.core.JdbcTemplate jdbc = new org.springframework.jdbc.core.JdbcTemplate(
                    context.getBean("mysqlDataSource", javax.sql.DataSource.class));
            jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
            context.getBean(PatientService.class).registerPatient(PatientRegisterRequest.of("여권기동환자", "900101-1000002", "M",
                    LocalDate.of(1990, 1, 1), "passport-startup@example.com", "010-6100-0002", "Y", passport));
            saveUser(context, 3);
        }
    }

    private Map<String, Object> passportRow() throws SQLException {
        try (Connection connection = DriverManager.getConnection(serverUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT patient_passport, passport_enc_version FROM " + DATABASE + ".patient")) {
            result.next();
            java.util.HashMap<String, Object> row = new java.util.HashMap<>();
            row.put("passport", result.getString(1));
            row.put("version", result.getObject(2));
            return row;
        }
    }

    private void saveUser(ConfigurableApplicationContext context, int index) {
        context.getBean(UserRepository.class).saveAndFlush(UserEntity.builder()
                .role(RoleType.STAFF)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("startup" + index))
                .password(Password.fromEncrypted("encoded-password"))
                .name("staff-" + index)
                .gender(Gender.MALE)
                .email(Email.of("startup" + index + "@example.com"))
                .telNum(PhoneNumber.of("010-6200-" + String.format("%04d", index)))
                .build());
    }

    @Test
    @DisplayName("새 DB에서 앱을 띄우면 기동 단계에서 키 확인 행을 만들고 정상 상태로 서비스를 시작한다")
    void newDatabaseStartsAndCreatesRow() throws SQLException {
        // given
        // when
        KeyIntegrityState state;
        try (ConfigurableApplicationContext context = start()) {
            state = context.getBean(KeyIntegrityGuard.class).state();
        }

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(keyCheckRows()).hasSize(1);
    }

    @Test
    @DisplayName("잘못된 암호화 키로 띄우면 기동이 실패하고 확인 행은 그대로다")
    void wrongEncryptionKeyFailsStartup() throws SQLException {
        // given
        seedPatientAndUser();
        List<Map<String, String>> before = keyCheckRows();

        // when
        Throwable thrown = catchThrowable(() -> start("--encryption.secret-key=" + EncryptionService.generateSecretKey()).close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);
        assertThat(keyCheckRows()).isEqualTo(before);
    }

    @Test
    @DisplayName("잘못된 블라인드 인덱스 키로 띄우면 기동이 실패하고 확인 행은 그대로다")
    void wrongHmacKeyFailsStartup() throws SQLException {
        // given
        seedPatientAndUser();
        List<Map<String, String>> before = keyCheckRows();

        // when
        Throwable thrown = catchThrowable(() -> start("--encryption.hmac-key=" + OTHER_HMAC_KEY).close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.HMAC_KEY_MISMATCH);
        assertThat(keyCheckRows()).isEqualTo(before);
    }

    @Test
    @DisplayName("기존 개인정보가 있는데 확인 행이 없으면 기동이 실패하고 행을 다시 만들지 않는다")
    void missingRowWithExistingDataFailsStartup() throws SQLException {
        // given
        seedPatientAndUser();
        rootExecute("DELETE FROM " + DATABASE + ".encryption_key_check");

        // when
        Throwable thrown = catchThrowable(() -> start().close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isEmpty();
    }

    @Test
    @DisplayName("확인 행이 손상되면 기동이 실패하고 손상된 행을 덮어쓰지 않는다")
    void corruptedRowFailsStartupAndIsNotOverwritten() throws SQLException {
        // given
        seedPatientAndUser();
        rootExecute("UPDATE " + DATABASE + ".encryption_key_check SET encrypted_label = 'corrupted', label_hmac = REPEAT('0', 64)");
        List<Map<String, String>> before = keyCheckRows();

        // when
        Throwable thrown = catchThrowable(() -> start().close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.BOTH_KEYS_MISMATCH);
        assertThat(keyCheckRows()).isEqualTo(before);
    }

    @Test
    @DisplayName("사용자만 있는 기존 DB를 잘못된 키로 처음 띄워도 확인 행을 만들지 않고 기동이 실패한다")
    void usersOnlyDatabaseWithWrongKeyFailsStartup() throws SQLException {
        // given
        try (ConfigurableApplicationContext context = start()) {
            saveUser(context, 2);
        }
        rootExecute("DELETE FROM " + DATABASE + ".encryption_key_check");

        // when
        Throwable thrown = catchThrowable(() -> start("--encryption.secret-key=" + EncryptionService.generateSecretKey()).close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isEmpty();
    }

    @Test
    @DisplayName("기존 DB도 명시 설정과 올바른 키라면 기존 데이터를 검증한 뒤 확인 행을 만들고 기동한다")
    void explicitInitializationWithCorrectKeysStarts() throws SQLException {
        // given
        seedPatientAndUser();
        rootExecute("DELETE FROM " + DATABASE + ".encryption_key_check");

        // when
        KeyIntegrityState state;
        try (ConfigurableApplicationContext context = start("--encryption.key-check.initialize-existing=true")) {
            state = context.getBean(KeyIntegrityGuard.class).state();
        }

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(keyCheckRows()).hasSize(1);
    }

    @Test
    @DisplayName("이관 전 평문 여권이 있는 기존 DB도 명시 초기화와 이관 설정으로 기동하면 확인 행이 생기고 여권이 암호화된다")
    void legacyPlaintextPassportDatabaseInitializesAndMigrates() throws SQLException {
        // given
        seedForeignPatient("M7654321");
        rootExecute("UPDATE " + DATABASE + ".patient SET patient_passport = 'M7654321', passport_enc_version = NULL");
        rootExecute("DELETE FROM " + DATABASE + ".encryption_key_check");

        // when
        KeyIntegrityState state;
        String decrypted;
        try (ConfigurableApplicationContext context = start(
                "--encryption.key-check.initialize-existing=true",
                "--patient.passport-encryption.migrate=true",
                "--patient.passport-encryption.backup-confirmed=true",
                "--patient.passport-encryption.exit-after-migration=false")) {
            state = context.getBean(KeyIntegrityGuard.class).state();
            decrypted = context.getBean(EncryptionService.class).decrypt((String) passportRow().get("passport"));
        }

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        assertThat(keyCheckRows()).hasSize(1);
        assertThat(passportRow().get("passport")).isNotEqualTo("M7654321");
        assertThat(((Number) passportRow().get("version")).intValue()).isEqualTo(1);
        assertThat(decrypted).isEqualTo("M7654321");
    }

    @Test
    @DisplayName("버전 1인데 여권 암호문이 손상된 기존 DB는 명시 초기화를 거부하고 기동이 실패한다")
    void damagedVersionedPassportRefusesExplicitInitialization() throws SQLException {
        // given
        seedForeignPatient("M7654322");
        rootExecute("UPDATE " + DATABASE + ".patient SET patient_passport = 'corrupted-ciphertext'");
        rootExecute("DELETE FROM " + DATABASE + ".encryption_key_check");

        // when
        Throwable thrown = catchThrowable(() -> start("--encryption.key-check.initialize-existing=true").close());

        // then
        assertThat(failedState(thrown)).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        assertThat(keyCheckRows()).isEmpty();
        assertThat(passportRow().get("passport")).isEqualTo("corrupted-ciphertext");
    }

    @Test
    @DisplayName("스케줄러 설정을 주지 않고 기동하면 기존처럼 스케줄 처리기가 등록된다")
    void defaultStartupKeepsSchedulingEnabled() {
        // given
        // when
        boolean registered;
        try (ConfigurableApplicationContext context = startWithoutSchedulingDefault()) {
            registered = context.getBeanNamesForType(
                    org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class).length > 0;
        }

        // then
        assertThat(registered).isTrue();
    }

    @Test
    @DisplayName("스케줄러를 끄고 기동하면 스케줄 처리기가 등록되지 않아 배치가 돌지 않는다")
    void disabledSchedulingRegistersNoScheduler() {
        // given
        // when
        boolean registered;
        try (ConfigurableApplicationContext context = startWithoutSchedulingDefault("--app.scheduling.enabled=false")) {
            registered = context.getBeanNamesForType(
                    org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class).length > 0;
        }

        // then
        assertThat(registered).isFalse();
    }
}
