package com.sleekydz86.emrclinical;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestContextManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class H2ContextIsolationTest {

    private static final Pattern H2_NAME = Pattern.compile("jdbc:h2:mem:([^;]+)");
    private static final String PROBE = "h2-isolation-probe";
    private static final String TABLE_COUNT =
            "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_SCHEMA) = 'public'";

    @SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class, properties = "emr.test.isolation-probe=base-key")
    @ActiveProfiles("test")
    static class SharedConfig {
    }

    @SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class, properties = "emr.test.isolation-probe=other-key")
    @ActiveProfiles("test")
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
    static class OtherKeyConfig {
    }

    @Test
    @DisplayName("캐시 키가 다른 컨텍스트는 다른 H2 DB 를 쓰고 그 컨텍스트가 뜨고 닫혀도 기존 컨텍스트의 표와 커밋된 데이터가 남는다")
    void otherContextDoesNotTouchSharedDatabase() throws Exception {
        // given
        ApplicationContext shared = load(SharedConfig.class);
        String sharedDb = h2Name(shared);
        JdbcTemplate sharedJdbc = jdbc(shared);
        Integer tablesBefore = sharedJdbc.queryForObject(TABLE_COUNT, Integer.class);
        sharedJdbc.update("DELETE FROM patient_number_counter WHERE counter_name = ?", PROBE);
        sharedJdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES (?, 7, CURRENT_TIMESTAMP)", PROBE);
        try {
            // when
            TestContextManager other = new TestContextManager(OtherKeyConfig.class);
            other.beforeTestClass();
            other.prepareTestInstance(new OtherKeyConfig());
            ConfigurableApplicationContext otherContext = (ConfigurableApplicationContext) other.getTestContext().getApplicationContext();
            String otherDb = h2Name(otherContext);
            String otherSecondary = secondaryName(otherContext);
            Integer otherTablesWhileOpen = jdbc(otherContext).queryForObject(TABLE_COUNT, Integer.class);
            other.afterTestClass();
            ApplicationContext reused = load(SharedConfig.class);

            // then
            assertThat(otherDb).isNotEqualTo(sharedDb);
            assertThat(otherSecondary).isNotEqualTo(secondaryName(shared));
            assertThat(otherTablesWhileOpen).isPositive();
            assertThat(otherContext.isActive()).isFalse();
            assertThat(reused).isSameAs(shared);
            assertThat(h2Name(reused)).isEqualTo(sharedDb);
            assertThat(sharedJdbc.queryForObject(TABLE_COUNT, Integer.class)).isEqualTo(tablesBefore);
            assertThat(sharedJdbc.queryForObject(
                    "SELECT current_value FROM patient_number_counter WHERE counter_name = ?", Long.class, PROBE)).isEqualTo(7L);
            assertThat(tableCountAfterClose(otherDb)).isZero();
        } finally {
            Integer counterTables = sharedJdbc.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'patient_number_counter'", Integer.class);
            if (counterTables != null && counterTables > 0) {
                sharedJdbc.update("DELETE FROM patient_number_counter WHERE counter_name = ?", PROBE);
            }
        }
    }

    @Test
    @DisplayName("같은 설정의 컨텍스트를 다시 불러오면 같은 컨텍스트와 같은 H2 DB 이름을 쓴다")
    void sameConfigurationReusesDatabase() throws Exception {
        // given
        ApplicationContext first = load(SharedConfig.class);

        // when
        ApplicationContext second = load(SharedConfig.class);

        // then
        assertThat(second).isSameAs(first);
        assertThat(h2Name(second)).isEqualTo(h2Name(first));
        assertThat(h2Name(first)).matches("emr_clinical_ctx\\d+");
        assertThat(secondaryName(first)).isEqualTo("emr_clinical_pg" + h2Name(first).substring("emr_clinical".length()));
        assertThat(nameOf(first.getEnvironment().getProperty("spring.datasource.mysql.url")))
                .isEqualTo(nameOf(first.getEnvironment().getProperty("spring.datasource.mysql.jdbc-url")))
                .isEqualTo(h2Name(first));
        assertThat(nameOf(first.getEnvironment().getProperty("spring.datasource.postgresql.url")))
                .isEqualTo(nameOf(first.getEnvironment().getProperty("spring.datasource.postgresql.jdbc-url")))
                .isEqualTo(secondaryName(first));
    }

    private int tableCountAfterClose(String database) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + database + ";IFEXISTS=TRUE;DATABASE_TO_LOWER=TRUE", "sa", "");
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(TABLE_COUNT)) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    private ApplicationContext load(Class<?> configClass) throws Exception {
        TestContextManager manager = new TestContextManager(configClass);
        manager.prepareTestInstance(configClass.getDeclaredConstructor().newInstance());
        return manager.getTestContext().getApplicationContext();
    }

    private JdbcTemplate jdbc(ApplicationContext context) {
        return new JdbcTemplate(context.getBean("mysqlDataSource", HikariDataSource.class));
    }

    private String secondaryName(ApplicationContext context) throws Exception {
        try (Connection connection = context.getBean("postgresqlDataSource", DataSource.class).getConnection()) {
            return nameOf(connection.getMetaData().getURL());
        }
    }

    private String nameOf(String url) {
        Matcher matcher = H2_NAME.matcher(url);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String h2Name(ApplicationContext context) {
        Matcher matcher = H2_NAME.matcher(context.getBean("mysqlDataSource", HikariDataSource.class).getJdbcUrl());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
