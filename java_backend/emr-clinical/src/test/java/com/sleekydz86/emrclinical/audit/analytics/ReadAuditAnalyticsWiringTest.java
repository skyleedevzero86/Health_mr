package com.sleekydz86.emrclinical.audit.analytics;

import com.sleekydz86.core.testsupport.EnabledWhenContainersAllowed;
import com.sleekydz86.emrclinical.audit.analytics.controller.ReadAuditAnalyticsController;
import com.sleekydz86.emrclinical.audit.analytics.repository.ReadAuditAnalyticsRepository;
import com.sleekydz86.emrclinical.audit.analytics.service.ReadAuditAnalyticsService;
import com.sleekydz86.emrclinical.config.TreatmentClickHouseStatisticsConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.testcontainers.clickhouse.ClickHouseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledWhenContainersAllowed
@Testcontainers(disabledWithoutDocker = true)
class ReadAuditAnalyticsWiringTest {

    @Container
    static final ClickHouseContainer CLICKHOUSE = new ClickHouseContainer("clickhouse/clickhouse-server:24.8");

    @Test
    @DisplayName("clickhouse 프로필에서 조회 기록 통계 빈이 기존 연결로 이어진다")
    void beansWireUnderClickhouseProfile() {
        // given
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("clickhouse");
            TestPropertyValues.of(
                    "audit.analytics.read.institution-scoped=true",
                    "treatment.clickhouse-statistics.datasource.driver-class-name=com.clickhouse.jdbc.ClickHouseDriver",
                    "treatment.clickhouse-statistics.datasource.jdbc-url=" + CLICKHOUSE.getJdbcUrl(),
                    "treatment.clickhouse-statistics.datasource.username=" + CLICKHOUSE.getUsername(),
                    "treatment.clickhouse-statistics.datasource.password=" + CLICKHOUSE.getPassword()
            ).applyTo(context);
            context.register(
                    TreatmentClickHouseStatisticsConfig.class,
                    ReadAuditAnalyticsRepository.class,
                    ReadAuditAnalyticsService.class,
                    ReadAuditAnalyticsController.class);

            // when
            context.refresh();

            // then
            assertThat(context.getBean(ReadAuditAnalyticsController.class)).isNotNull();
            NamedParameterJdbcTemplate template = context.getBean(
                    "treatmentClickhouseNamedParameterJdbcTemplate", NamedParameterJdbcTemplate.class);
            Integer one = template.getJdbcTemplate().queryForObject("SELECT 1", Integer.class);
            assertThat(one).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("기관별 분리 설정이 없으면 clickhouse 프로필이어도 조회 기록 통계 주소가 열리지 않는다")
    void controllerAbsentWithoutInstitutionScope() {
        // given
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("clickhouse");
            context.register(ReadAuditAnalyticsController.class);

            // when
            context.refresh();

            // then
            assertThat(context.getBeansOfType(ReadAuditAnalyticsController.class)).isEmpty();
        }
    }

    @Test
    @DisplayName("clickhouse 프로필이 없으면 조회 기록 통계 빈이 만들어지지 않는다")
    void beansAbsentWithoutProfile() {
        // given
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(
                    ReadAuditAnalyticsRepository.class,
                    ReadAuditAnalyticsService.class,
                    ReadAuditAnalyticsController.class);

            // when
            context.refresh();

            // then
            assertThat(context.getBeansOfType(ReadAuditAnalyticsController.class)).isEmpty();
        }
    }
}
