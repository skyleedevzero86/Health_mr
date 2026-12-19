package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.descriptor.converter.spi.JpaAttributeConverter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.hibernate.SpringBeanContainer;

import javax.crypto.AEADBadTagException;
import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class EncryptionContextIsolationTest {

    private static final String RRN = "900101-1999991";
    private static final String TEL = "010-0000-2222";
    private static final String EMAIL = "isolation@example.test";
    private static final String PASSPORT = "M00000002";

    @Test
    @DisplayName("키가 다른 두 컨텍스트가 함께 살아 있을 때 각 컨텍스트는 저장과 조회와 블라인드 인덱스에 자기 키만 쓴다")
    void eachContextUsesItsOwnKeys() {
        // given
        try (ConfigurableApplicationContext contextA = start("isolation_a", (byte) 0x31, "synthetic-isolation-hmac-a");
             ConfigurableApplicationContext contextB = start("isolation_b", (byte) 0x42, "synthetic-isolation-hmac-b")) {

            // when
            Long patientA = register(contextA, "격리환자A");
            Long patientB = register(contextB, "격리환자B");
            Map<String, Object> rowA = rawRow(contextA, patientA);
            Map<String, Object> rowB = rawRow(contextB, patientB);

            // then
            assertStoredWithOwnKeys(contextA, contextB, rowA);
            assertStoredWithOwnKeys(contextB, contextA, rowB);
            assertReadBack(contextA, patientA);
            assertReadBack(contextB, patientB);
        }
    }

    @Test
    @DisplayName("키가 다른 컨텍스트 B 가 닫힌 뒤에도 컨텍스트 A 는 자기 키로 저장하고 조회한다")
    void contextAKeepsWorkingAfterContextBCloses() {
        // given
        try (ConfigurableApplicationContext contextA = start("lifecycle_a", (byte) 0x53, "synthetic-lifecycle-hmac-a")) {
            ConfigurableApplicationContext contextB = start("lifecycle_b", (byte) 0x64, "synthetic-lifecycle-hmac-b");
            try (contextB) {
                register(contextB, "수명환자B");
            }

            // when
            Long patientA = register(contextA, "수명환자A");
            Map<String, Object> rowA = rawRow(contextA, patientA);

            // then
            assertThat(contextB.isActive()).isFalse();
            assertThat(contextA.getBean(EncryptionService.class).decrypt((String) rowA.get("patient_rrn"))).isEqualTo(RRN);
            assertThat(rowA.get("rrn_hmac")).isEqualTo(contextA.getBean(BlindIndexService.class).hmacRrn(RRN));
            assertReadBack(contextA, patientA);
        }
    }

    @Test
    @DisplayName("MySQL 과 PostgreSQL 두 EMF 모두 Spring 빈 컨테이너로 변환기를 만들고 변환기는 자기 컨텍스트의 암호화 서비스를 쓴다")
    void bothEntityManagerFactoriesUseSpringBeanContainer() {
        // given
        try (ConfigurableApplicationContext context = start("container_check", (byte) 0x75, "synthetic-container-hmac")) {
            EncryptionService own = context.getBean(EncryptionService.class);

            // when
            Object mysql = factory(context, "mysqlEntityManagerFactory").getProperties().get("hibernate.resource.beans.container");
            Object postgresql = factory(context, "postgresqlEntityManagerFactory").getProperties().get("hibernate.resource.beans.container");
            String general = (String) converter(context, EncryptedStringConverter.class).toRelationalValue(RRN);
            String passport = (String) converter(context, PassportEncryptedConverter.class).toRelationalValue(PASSPORT);

            // then
            assertThat(mysql).isInstanceOf(SpringBeanContainer.class);
            assertThat(postgresql).isInstanceOf(SpringBeanContainer.class);
            assertThat(own.decrypt(general)).isEqualTo(RRN);
            assertThat(own.decrypt(passport)).isEqualTo(PASSPORT);
        }
    }

    private void assertStoredWithOwnKeys(ConfigurableApplicationContext owner, ConfigurableApplicationContext other, Map<String, Object> row) {
        EncryptionService ownEncryption = owner.getBean(EncryptionService.class);
        EncryptionService otherEncryption = other.getBean(EncryptionService.class);
        String rrnCipher = (String) row.get("patient_rrn");
        String passportCipher = (String) row.get("patient_passport");
        assertThat(rrnCipher).doesNotContain("1999991");
        assertThat(ownEncryption.decrypt(rrnCipher)).isEqualTo(RRN);
        assertThat(ownEncryption.decrypt(passportCipher)).isEqualTo(PASSPORT);
        assertThatThrownBy(() -> otherEncryption.decrypt(rrnCipher)).hasRootCauseInstanceOf(AEADBadTagException.class);
        assertThatThrownBy(() -> otherEncryption.decrypt(passportCipher)).hasRootCauseInstanceOf(AEADBadTagException.class);
        assertThat(row.get("rrn_hmac")).isEqualTo(owner.getBean(BlindIndexService.class).hmacRrn(RRN));
        assertThat(row.get("rrn_hmac")).isNotEqualTo(other.getBean(BlindIndexService.class).hmacRrn(RRN));
        assertThat(row.get("tel_hmac")).isEqualTo(owner.getBean(BlindIndexService.class).hmacPhone(TEL));
        assertThat(row.get("tel_hmac")).isNotEqualTo(other.getBean(BlindIndexService.class).hmacPhone(TEL));
        assertThat(row.get("email_hmac")).isEqualTo(owner.getBean(BlindIndexService.class).hmacEmail(EMAIL));
        assertThat(row.get("email_hmac")).isNotEqualTo(other.getBean(BlindIndexService.class).hmacEmail(EMAIL));
        assertThat(row.get("passport_hmac")).isEqualTo(owner.getBean(BlindIndexService.class).hmacPassport(PASSPORT));
        assertThat(row.get("passport_hmac")).isNotEqualTo(other.getBean(BlindIndexService.class).hmacPassport(PASSPORT));
    }

    private void assertReadBack(ConfigurableApplicationContext context, Long patientNo) {
        PatientEntity patient = context.getBean(PatientService.class).getPatientByNo(patientNo);
        assertThat(patient.getPatientRrnValue()).isEqualTo(RRN);
        assertThat(patient.getPatientTelValue()).isEqualTo(PhoneNumber.of(TEL).getValue());
        assertThat(patient.getPatientEmailValue()).isEqualTo(EMAIL);
        assertThat(patient.getPatientPassport()).isEqualTo(PASSPORT);
    }

    private Long register(ConfigurableApplicationContext context, String name) {
        JdbcTemplate jdbc = new JdbcTemplate(context.getBean("mysqlDataSource", DataSource.class));
        Integer counters = jdbc.queryForObject("SELECT COUNT(*) FROM patient_number_counter", Integer.class);
        if (counters == null || counters == 0) {
            jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, CURRENT_TIMESTAMP)");
        }
        jdbc.update("DELETE FROM patient");
        PatientEntity saved = context.getBean(PatientService.class).registerPatient(PatientRegisterRequest.of(name, RRN, "M",
                LocalDate.of(1990, 1, 1), EMAIL, TEL, "Y", PASSPORT));
        return saved.getPatientNo().getValue();
    }

    private Map<String, Object> rawRow(ConfigurableApplicationContext context, Long patientNo) {
        JdbcTemplate jdbc = new JdbcTemplate(context.getBean("mysqlDataSource", DataSource.class));
        return jdbc.queryForMap("SELECT patient_rrn, patient_passport, rrn_hmac, tel_hmac, email_hmac, passport_hmac FROM patient WHERE patient_no = ?", patientNo);
    }

    private SessionFactoryImplementor factory(ConfigurableApplicationContext context, String name) {
        return context.getBean(name, EntityManagerFactory.class).unwrap(SessionFactoryImplementor.class);
    }

    private JpaAttributeConverter<Object, Object> converter(ConfigurableApplicationContext context, Class<?> type) {
        return EncryptionCompatibilityFixtureTest.hibernateConverter(context, type);
    }

    private ConfigurableApplicationContext start(String database, byte keyByte, String hmacKey) {
        byte[] key = new byte[32];
        Arrays.fill(key, keyByte);
        return EncryptionCompatibilityFixtureTest.startWithKeys(database, Base64.getEncoder().encodeToString(key), hmacKey);
    }
}
