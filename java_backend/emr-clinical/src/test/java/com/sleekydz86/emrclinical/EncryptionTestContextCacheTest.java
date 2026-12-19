package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestContextManager;

import static org.assertj.core.api.Assertions.assertThat;

class EncryptionTestContextCacheTest {

    private static final String H2_OPTIONS = EncryptionCompatibilityFixtureTest.H2_OPTIONS;

    @SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
    @ActiveProfiles("test")
    static class CachedConfig {
    }

    @SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class, properties = {
            "spring.datasource.mysql.url=jdbc:h2:mem:cache_dirty" + H2_OPTIONS,
            "spring.datasource.mysql.jdbc-url=jdbc:h2:mem:cache_dirty" + H2_OPTIONS,
            "spring.datasource.postgresql.url=jdbc:h2:mem:cache_dirty_pg" + H2_OPTIONS,
            "spring.datasource.postgresql.jdbc-url=jdbc:h2:mem:cache_dirty_pg" + H2_OPTIONS
    })
    @ActiveProfiles("test")
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
    static class DirtyConfig {
    }

    @Test
    @DisplayName("DirtiesContext 로 다른 시험 컨텍스트가 닫힌 뒤 캐시된 컨텍스트를 다시 써도 Hibernate 변환기는 그 컨텍스트의 암호화 서비스로 동작한다")
    void cachedContextConvertersSurviveClosingAnotherContext() throws Exception {
        // given
        ApplicationContext cached = loadContext(CachedConfig.class);
        TestContextManager dirty = new TestContextManager(DirtyConfig.class);
        dirty.beforeTestClass();
        dirty.prepareTestInstance(new DirtyConfig());
        ConfigurableApplicationContext dirtyContext = (ConfigurableApplicationContext) dirty.getTestContext().getApplicationContext();

        // when
        dirty.afterTestClass();
        ApplicationContext reused = loadContext(CachedConfig.class);
        ConfigurableApplicationContext reusedContext = (ConfigurableApplicationContext) reused;
        String general = (String) EncryptionCompatibilityFixtureTest.hibernateConverter(reusedContext, EncryptedStringConverter.class)
                .toRelationalValue("cache-value");
        String passport = (String) EncryptionCompatibilityFixtureTest.hibernateConverter(reusedContext, PassportEncryptedConverter.class)
                .toRelationalValue("M00000003");
        Object generalRead = EncryptionCompatibilityFixtureTest.hibernateConverter(reusedContext, EncryptedStringConverter.class)
                .toDomainValue(general);

        // then
        assertThat(reused).isSameAs(cached);
        assertThat(dirtyContext.isActive()).isFalse();
        assertThat(reused.getBean(EncryptionService.class).decrypt(general)).isEqualTo("cache-value");
        assertThat(reused.getBean(EncryptionService.class).decrypt(passport)).isEqualTo("M00000003");
        assertThat(generalRead).isEqualTo("cache-value");
    }

    private ApplicationContext loadContext(Class<?> configClass) throws Exception {
        TestContextManager manager = new TestContextManager(configClass);
        manager.prepareTestInstance(configClass.getDeclaredConstructor().newInstance());
        return manager.getTestContext().getApplicationContext();
    }
}
