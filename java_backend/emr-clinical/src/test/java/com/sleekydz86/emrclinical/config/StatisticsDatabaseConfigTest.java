package com.sleekydz86.emrclinical.config;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.Mockito.mock;

class StatisticsDatabaseConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JdbcTemplateAutoConfiguration.class))
            .withUserConfiguration(MySqlConfig.class, StatisticsDatabaseConfig.class, TreatmentClickHouseStatisticsConfig.class)
            .withPropertyValues("CLICKHOUSE_URL=jdbc:clickhouse://127.0.0.1:1/none");

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "clickhouse"})
    @DisplayName("프로필과 상관없이 통계 조회 부품은 하나이고 이름 없이 받는 접속과 조회 도구는 MySQL 것이다")
    void keepsMySqlAsDefault(String profile) {
        // given
        ApplicationContextRunner chosen = runner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profile));

        // when
        // then
        chosen.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(StatisticsDatabase.class);
            Reader reader = context.getBean(Reader.class);
            assertThat(reader.dataSource()).isSameAs(context.getBean("mysqlDataSource"));
            assertThat(reader.jdbc().getJdbcTemplate().getDataSource()).isSameAs(context.getBean("mysqlDataSource"));
        });
    }

    @Test
    @DisplayName("ClickHouse 에 접속할 수 없어도 앱 설정은 뜨고 통계 조회만 503 으로 실패한다")
    void startsWithoutClickHouse() {
        // given
        TenantContext.setTenantId("T001");

        // when
        // then
        runner.run(context -> assertThatThrownBy(() -> context.getBean(StatisticsDatabase.class).reflection())
                .asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE)));
    }

    @Test
    @DisplayName("통계 연결 수를 정하지 않으면 전용 연결을 만들지 않고 사용 중 표시를 일반 업무 연결로 남긴다")
    void sharesPoolByDefault() {
        // given
        // when
        // then
        runner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean("statisticsUseDataSource");
            assertUses(context.getBean(StatisticsDatabase.class), context.getBean("mysqlDataSource", DataSource.class));
        });
    }

    @Test
    @DisplayName("통계 연결 수를 정하면 사용 중 표시를 같은 MySQL 의 전용 연결로 남기고 일반 업무 연결은 그대로이며 앱이 꺼지면 닫는다")
    void separatesPool() {
        // given
        HikariDataSource shared = new HikariDataSource();
        shared.setDriverClassName("com.mysql.cj.jdbc.Driver");
        shared.setJdbcUrl("jdbc:mysql://127.0.0.1:1/none");
        shared.setUsername("someone");
        shared.setPassword("something");
        shared.addDataSourceProperty("connectTimeout", "1000");
        shared.setMaximumPoolSize(8);
        HikariDataSource[] made = new HikariDataSource[1];

        // when
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JdbcTemplateAutoConfiguration.class))
                .withBean("mysqlDataSource", DataSource.class, () -> shared)
                .withUserConfiguration(StatisticsDatabaseConfig.class)
                .withPropertyValues("CLICKHOUSE_URL=jdbc:clickhouse://127.0.0.1:1/none", "statistics.use-pool-size=2")
                .run(context -> {
                    // then
                    assertThat(context).hasNotFailed().hasSingleBean(StatisticsDatabase.class);
                    made[0] = context.getBean("statisticsUseDataSource", HikariDataSource.class);
                    assertThat(made[0].getMaximumPoolSize()).isEqualTo(2);
                    assertThat(made[0].getJdbcUrl()).isEqualTo(shared.getJdbcUrl());
                    assertThat(made[0].getUsername()).isEqualTo("someone");
                    assertThat(made[0].getPassword()).isEqualTo("something");
                    assertThat(made[0].getDataSourceProperties()).isEqualTo(shared.getDataSourceProperties());
                    assertUses(context.getBean(StatisticsDatabase.class), made[0]);
                    assertThat(shared.getMaximumPoolSize()).isEqualTo(8);
                    assertThat(context.getBean(NamedParameterJdbcTemplate.class).getJdbcTemplate().getDataSource()).isSameAs(shared);
                });
        assertThat(made[0].isClosed()).isTrue();
    }

    private static void assertUses(StatisticsDatabase database, DataSource expected) {
        Object uses = ReflectionTestUtils.getField(database, "uses");
        JdbcTemplate mysql = (JdbcTemplate) ReflectionTestUtils.getField(uses, "mysql");
        TransactionTemplate transaction = (TransactionTemplate) ReflectionTestUtils.getField(uses, "transaction");
        assertThat(mysql.getDataSource()).isSameAs(expected);
        assertThat(((DataSourceTransactionManager) transaction.getTransactionManager()).getDataSource()).isSameAs(expected);
    }

    record Reader(DataSource dataSource, NamedParameterJdbcTemplate jdbc) {
    }

    @Configuration(proxyBeanMethods = false)
    static class MySqlConfig {

        @Bean
        DataSource mysqlDataSource() {
            return mock(DataSource.class);
        }

        @Bean
        Reader reader(DataSource dataSource, NamedParameterJdbcTemplate jdbc) {
            return new Reader(dataSource, jdbc);
        }
    }
}
