package com.sleekydz86.emrclinical.config;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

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
