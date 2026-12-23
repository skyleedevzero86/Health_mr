package com.sleekydz86.emrclinical.audit.analytics;

import com.sleekydz86.core.testsupport.EnabledWhenContainersAllowed;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditDailyResponse;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditUserResponse;
import com.sleekydz86.emrclinical.audit.analytics.repository.ReadAuditAnalyticsRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.clickhouse.ClickHouseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledWhenContainersAllowed
@Testcontainers(disabledWithoutDocker = true)
class ReadAuditAnalyticsClickHouseTest {

    @Container
    static final ClickHouseContainer CLICKHOUSE = new ClickHouseContainer("clickhouse/clickhouse-server:24.8");

    private static NamedParameterJdbcTemplate template;
    private static ReadAuditAnalyticsRepository repository;

    @BeforeAll
    static void createTable() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                CLICKHOUSE.getJdbcUrl(), CLICKHOUSE.getUsername(), CLICKHOUSE.getPassword());
        template = new NamedParameterJdbcTemplate(dataSource);
        String ddl = Files.readString(Path.of("..", "pipeline-python", "sql", "clickhouse", "analytics_read_audit_daily.sql"));
        template.getJdbcTemplate().execute(ddl);
        insert("2026-12-12", 9, "Patient", 2, 2);
        insert("2026-12-13", 9, "Patient", 3, 2);
        insert("2026-12-13", 9, "BloodBank", 1, 1);
        insert("2026-12-13", 10, "Patient", 5, 4);
        insert("2026-12-20", 11, "Patient", 99, 99);
        repository = new ReadAuditAnalyticsRepository(template);
    }

    private static void insert(String day, long userId, String entityType, long readCount, long uniqueTargetCount) {
        template.update(
                "INSERT INTO analytics_read_audit_daily VALUES (:day, :userId, :entityType, :readCount, :unique)",
                new MapSqlParameterSource()
                        .addValue("day", Date.valueOf(day))
                        .addValue("userId", userId)
                        .addValue("entityType", entityType)
                        .addValue("readCount", readCount)
                        .addValue("unique", uniqueTargetCount));
    }

    @Test
    @DisplayName("일별 조회 건수와 직원 수를 날짜순으로 센다")
    void dailyCountsRowsAndUsers() {
        // given
        LocalDate start = LocalDate.of(2026, 12, 12);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        List<ReadAuditDailyResponse> result = repository.findDaily(start, end);

        // then
        assertThat(result).containsExactly(
                new ReadAuditDailyResponse(LocalDate.of(2026, 12, 12), 2, 1),
                new ReadAuditDailyResponse(LocalDate.of(2026, 12, 13), 9, 2));
    }

    @Test
    @DisplayName("기간 밖 날짜는 포함하지 않는다")
    void outsideRangeIsExcluded() {
        // given
        LocalDate start = LocalDate.of(2026, 12, 12);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        List<ReadAuditUserResponse> result = repository.findTopUsers(start, end, 10);

        // then
        assertThat(result).extracting(ReadAuditUserResponse::userId).doesNotContain(11L);
    }

    @Test
    @DisplayName("직원별로 조회 건수가 많은 순서로 돌려준다")
    void topUsersAreOrderedByReadCount() {
        // given
        LocalDate start = LocalDate.of(2026, 12, 12);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        List<ReadAuditUserResponse> result = repository.findTopUsers(start, end, 10);

        // then
        assertThat(result).containsExactly(
                new ReadAuditUserResponse(9, 6, 5),
                new ReadAuditUserResponse(10, 5, 4));
    }

    @Test
    @DisplayName("limit만큼만 돌려준다")
    void limitIsApplied() {
        // given
        LocalDate start = LocalDate.of(2026, 12, 12);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        List<ReadAuditUserResponse> result = repository.findTopUsers(start, end, 1);

        // then
        assertThat(result).hasSize(1);
        assertThat(result.get(0).userId()).isEqualTo(9L);
    }
}
