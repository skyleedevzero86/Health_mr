package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StatisticsDatabaseTest {

    private static final String SQL = "SELECT 1 FROM analytics_visit_hourly WHERE intt_cd = :inttCd";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);
    private static final RowMapper<Integer> ROW = (rs, rowNum) -> 1;

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final StatisticsDatabase database = new StatisticsDatabase(jdbc, mock(DataSource.class), mock(StatisticsResultUses.class));

    @BeforeEach
    void actAsInstitution() {
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("적재 상태는 파이프라인이 남기는 세 작업의 실패를 모두 세고 지연은 진료 통계의 성공으로 잰다")
    void loadStateCountsEveryLoadingJob() throws Exception {
        // given
        Path pipeline = Path.of("../pipeline-python/jobs/sync_statistics.py");
        List<String> names = Pattern.compile("(?m)^(?:JOB_NAME|FULL_JOB_NAME|PAYMENT_JOB_NAME) = \"(\\w+)\"")
                .matcher(Files.readString(pipeline)).results().map(found -> found.group(1)).toList();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        when(jdbc.query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of(new StatisticsLoadState(1L, 2L)));

        // when
        StatisticsLoadState state = database.loadState();

        // then
        assertThat(state.failures()).isEqualTo(2L);
        assertThat(names).hasSize(3);
        String jobs = sql.getValue().substring(sql.getValue().indexOf("job_name IN"));
        assertThat(names).allSatisfy(name -> assertThat(jobs).contains("'" + name + "'"));
        assertThat(sql.getValue()).contains("status = 'SUCCESS' AND job_name <> 'sync_payment_statistics'");
    }

    @Test
    @DisplayName("조회할 때마다 지금 병원과 시작일과 종료일을 값으로 넘긴다")
    void passesCurrentInstitution() {
        // given
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        when(jdbc.query(anyString(), parameters.capture(), any(RowMapper.class))).thenReturn(List.of(1));

        // when
        List<Integer> rows = database.query(SQL, DAY, DAY.plusDays(6), ROW);
        TenantContext.setTenantId("T002");
        database.query(SQL, DAY, DAY, ROW);

        // then
        assertThat(rows).containsExactly(1);
        assertThat(parameters.getAllValues()).extracting(values -> values.getValue("inttCd")).containsExactly("T001", "T002");
        assertThat(parameters.getAllValues().getFirst().getValue("startDate")).isEqualTo("2026-12-01");
        assertThat(parameters.getAllValues().getFirst().getValue("endDate")).isEqualTo("2026-12-07");
    }

    @Test
    @DisplayName("고른 병원이 없으면 관리자라도 403 이고 아무것도 읽지 않는다")
    void refusesWithoutInstitution() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        // then
        assertThatThrownBy(() -> database.query(SQL, DAY, DAY, ROW)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(database::reflection).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    @DisplayName("병원 조건이 없는 조회는 실행하지 않는다")
    void refusesQueryWithoutInstitutionCondition() {
        // given
        String withoutInstitution = "SELECT 1 FROM analytics_visit_hourly WHERE metric_date = :startDate";

        // when
        // then
        assertThatThrownBy(() -> database.query(withoutInstitution, DAY, DAY, ROW)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    @DisplayName("ClickHouse 를 읽지 못하면 503 으로 알리고 접속 주소 같은 원문은 응답에 넣지 않는다")
    void tellsUnavailableWhenReadFails() {
        // given
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenThrow(new DataAccessResourceFailureException("connect to clickhouse.internal:8123 failed"));

        // when
        // then
        assertThatThrownBy(() -> database.query(SQL, DAY, DAY, ROW)).asInstanceOf(type(BaseException.class)).satisfies(error -> {
            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE);
            assertThat(error.getMessage()).isEqualTo("통계 자료를 읽지 못했습니다. 잠시 뒤 다시 조회해 주세요.");
        });
        assertThatThrownBy(database::reflection).asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE));
        assertThat(ErrorCode.STATISTICS_UNAVAILABLE.getStatus()).isEqualTo(503);
    }

    @ParameterizedTest
    @CsvSource({"0,false", "300,false", "301,true", "86400,true"})
    @DisplayName("마지막으로 모은 시각을 알리고 5분을 넘기면 밀렸다고 알린다")
    void tellsDelay(long seconds, boolean delayed) throws SQLException {
        // given
        long reflected = 1798349460L;
        times(reflected, reflected + seconds);

        // when
        StatisticsReflection reflection = database.reflection();

        // then
        assertThat(reflection.reflectedAt()).isEqualTo(LocalDateTime.ofInstant(Instant.ofEpochSecond(reflected), ZoneId.systemDefault()));
        assertThat(reflection.delayed()).isEqualTo(delayed);
    }

    @Test
    @DisplayName("한 번도 모으지 않았으면 0 으로 보이지 않게 503 으로 알린다")
    void tellsUnavailableBeforeFirstSync() throws SQLException {
        // given
        times(0, 1798349460L);

        // when
        // then
        assertThatThrownBy(database::reflection).asInstanceOf(type(BaseException.class)).satisfies(error -> {
            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE);
            assertThat(error.getMessage()).contains("아직 한 번도 모으지 않았습니다");
        });
    }

    @Test
    @DisplayName("반영 시각은 분까지 적는다")
    void writesReflectionToMinute() {
        // given
        StatisticsReflection reflection = new StatisticsReflection(DAY.atTime(9, 5, 59), false);

        // when
        String text = reflection.text();

        // then
        assertThat(text).isEqualTo("2026-12-01 09:05까지 반영");
        verifyNoInteractions(jdbc);
    }

    private void times(long reflected, long checked) throws SQLException {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("reflected")).thenReturn(reflected);
        when(row.getLong("checked")).thenReturn(checked);
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(call -> List.of(call.getArgument(2, RowMapper.class).mapRow(row, 0)));
    }
}
