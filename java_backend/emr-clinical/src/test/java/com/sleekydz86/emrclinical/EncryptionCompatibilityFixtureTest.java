package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.descriptor.converter.spi.JpaAttributeConverter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class EncryptionCompatibilityFixtureTest {

    static final String H2_OPTIONS = ";MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=USER,VALUE,KEY,YEAR";
    static final byte SYNTHETIC_AES_KEY_BYTE = 0x5A;
    static final String SYNTHETIC_HMAC_KEY = "synthetic-compat-hmac-key";
    static final String RRN = "900101-1234567";
    static final String TEL = "010-0000-1111";
    static final String EMAIL = "Compat.User@Example.TEST";
    static final String PASSPORT = "M00000001";

    @Test
    @EnabledIfEnvironmentVariable(named = "COMPAT_GENERATE", matches = "[a-z0-9-]+")
    @DisplayName("호환 기준 자료 생성: 합성 키로 Hibernate 가 실제로 쓰는 변환기의 암호문과 블라인드 인덱스 HMAC 을 파일로 남긴다")
    void generateFixture() throws Exception {
        // given
        String label = System.getenv("COMPAT_GENERATE");
        try (ConfigurableApplicationContext context = start("compat_generate_" + label.replace('-', '_'))) {
            JpaAttributeConverter<Object, Object> general = hibernateConverter(context, EncryptedStringConverter.class);
            JpaAttributeConverter<Object, Object> passport = hibernateConverter(context, PassportEncryptedConverter.class);
            BlindIndexService blindIndex = context.getBean(BlindIndexService.class);

            // when
            Properties fixture = new Properties();
            fixture.setProperty("label", label);
            fixture.setProperty("rrn.cipher", (String) general.toRelationalValue(RRN));
            fixture.setProperty("tel.cipher", (String) general.toRelationalValue(TEL));
            fixture.setProperty("email.cipher", (String) general.toRelationalValue(EMAIL));
            fixture.setProperty("passport.cipher", (String) passport.toRelationalValue(PASSPORT));
            fixture.setProperty("rrn.hmac", blindIndex.hmacRrn(RRN));
            fixture.setProperty("tel.hmac", blindIndex.hmacPhone(TEL));
            fixture.setProperty("email.hmac", blindIndex.hmacEmail(EMAIL));
            fixture.setProperty("passport.hmac", blindIndex.hmacPassport(PASSPORT));
            Path out = Path.of("build", "compat", "encryption-compat-" + label + ".properties");
            Files.createDirectories(out.getParent());
            try (Writer writer = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
                for (String key : new java.util.TreeSet<>(fixture.stringPropertyNames())) {
                    writer.write(key + "=" + fixture.getProperty(key) + "\n");
                }
            }

            // then
            assertThat(Files.size(out)).isPositive();
        }
    }

    @Test
    @DisplayName("호환 기준 검증: 고정 자료의 암호문은 Hibernate 변환기로 원문이 되고 같은 원문과 키의 HMAC 은 고정 값과 같다")
    void verifyFixtures() throws Exception {
        // given
        Resource[] fixtures = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:compat/encryption-compat-*.properties");
        assertThat(fixtures).isNotEmpty();
        try (ConfigurableApplicationContext context = start("compat_verify")) {
            JpaAttributeConverter<Object, Object> general = hibernateConverter(context, EncryptedStringConverter.class);
            JpaAttributeConverter<Object, Object> passport = hibernateConverter(context, PassportEncryptedConverter.class);
            BlindIndexService blindIndex = context.getBean(BlindIndexService.class);

            java.util.List<String> verifiedLabels = new java.util.ArrayList<>();
            for (Resource resource : fixtures) {
                Properties fixture = new Properties();
                try (InputStream in = resource.getInputStream()) {
                    fixture.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
                }

                // when
                Object rrn = general.toDomainValue(fixture.getProperty("rrn.cipher"));
                Object tel = general.toDomainValue(fixture.getProperty("tel.cipher"));
                Object email = general.toDomainValue(fixture.getProperty("email.cipher"));
                Object passportValue = passport.toDomainValue(fixture.getProperty("passport.cipher"));

                // then
                String label = fixture.getProperty("label");
                assertThat(rrn).as(label + " rrn").isEqualTo(RRN);
                assertThat(tel).as(label + " tel").isEqualTo(TEL);
                assertThat(email).as(label + " email").isEqualTo(EMAIL);
                assertThat(passportValue).as(label + " passport").isEqualTo(PASSPORT);
                assertThat(fixture.getProperty("rrn.cipher")).as(label + " rrn 암호문에 원문 없음").doesNotContain("1234567");
                assertThat(blindIndex.hmacRrn(RRN)).as(label + " rrn hmac").isEqualTo(fixture.getProperty("rrn.hmac"));
                assertThat(blindIndex.hmacRrn("9001011234567")).as(label + " rrn 하이픈 정규화").isEqualTo(fixture.getProperty("rrn.hmac"));
                assertThat(blindIndex.hmacPhone(TEL)).as(label + " tel hmac").isEqualTo(fixture.getProperty("tel.hmac"));
                assertThat(blindIndex.hmacEmail(EMAIL)).as(label + " email hmac").isEqualTo(fixture.getProperty("email.hmac"));
                assertThat(blindIndex.hmacEmail(" compat.user@example.test ")).as(label + " email 정규화").isEqualTo(fixture.getProperty("email.hmac"));
                assertThat(blindIndex.hmacPassport(PASSPORT)).as(label + " passport hmac").isEqualTo(fixture.getProperty("passport.hmac"));
                verifiedLabels.add(label);
            }
            assertThat(verifiedLabels).contains("v1-before", "v2-after");
        }
    }

    static ConfigurableApplicationContext start(String database) {
        byte[] key = new byte[32];
        Arrays.fill(key, SYNTHETIC_AES_KEY_BYTE);
        return startWithKeys(database, Base64.getEncoder().encodeToString(key), SYNTHETIC_HMAC_KEY);
    }

    static ConfigurableApplicationContext startWithKeys(String database, String aesKeyBase64, String hmacKey) {
        return new SpringApplicationBuilder(EmrClinicalApplicationTests.TestApp.class).run(
                "--spring.profiles.active=test",
                "--server.port=0",
                "--management.server.port=0",
                "--app.scheduling.enabled=false",
                "--encryption.secret-key=" + aesKeyBase64,
                "--encryption.hmac-key=" + hmacKey,
                "--spring.datasource.mysql.url=jdbc:h2:mem:" + database + H2_OPTIONS,
                "--spring.datasource.mysql.jdbc-url=jdbc:h2:mem:" + database + H2_OPTIONS,
                "--spring.datasource.postgresql.url=jdbc:h2:mem:" + database + "_pg" + H2_OPTIONS,
                "--spring.datasource.postgresql.jdbc-url=jdbc:h2:mem:" + database + "_pg" + H2_OPTIONS);
    }

    @SuppressWarnings("unchecked")
    static JpaAttributeConverter<Object, Object> hibernateConverter(ConfigurableApplicationContext context, Class<?> converterType) {
        SessionFactoryImplementor factory = context.getBean("mysqlEntityManagerFactory", EntityManagerFactory.class)
                .unwrap(SessionFactoryImplementor.class);
        AtomicReference<JpaAttributeConverter<Object, Object>> found = new AtomicReference<>();
        factory.getMappingMetamodel().getEntityDescriptor(PatientEntity.class).forEachSelectable((index, selectable) -> {
            if (selectable.getJdbcMapping().getValueConverter() instanceof JpaAttributeConverter<?, ?> converter
                    && converter.getConverterJavaType().getJavaTypeClass() == converterType) {
                found.compareAndSet(null, (JpaAttributeConverter<Object, Object>) converter);
            }
        });
        assertThat(found.get()).as(converterType.getSimpleName()).isNotNull();
        return found.get();
    }
}
