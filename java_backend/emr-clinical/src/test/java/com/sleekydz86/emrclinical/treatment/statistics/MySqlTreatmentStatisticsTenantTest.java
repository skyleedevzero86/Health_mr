package com.sleekydz86.emrclinical.treatment.statistics;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.statistics.mysql.repository.MySqlTreatmentStatisticsRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class MySqlTreatmentStatisticsTenantTest {

    private NamedParameterJdbcTemplate jdbc;
    private MySqlTreatmentStatisticsRepository repository;
    private final LocalDate from = LocalDate.of(2026, 12, 1);
    private final LocalDate to = LocalDate.of(2026, 12, 21);

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        jdbc = mock(NamedParameterJdbcTemplate.class);
        repository = new MySqlTreatmentStatisticsRepository(jdbc);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void actAs(String institution) {
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    private void assertScoped(ArgumentCaptor<String> sql, ArgumentCaptor<SqlParameterSource> params, int minimumConditions) {
        int conditions = sql.getValue().split("intt_cd = :inttCd", -1).length - 1;
        assertTrue(conditions >= minimumConditions, "기관 조건 개수 " + conditions);
        assertEquals("T001", params.getValue().getValue("inttCd"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("요약 조회는 뷰와 고유환자 하위조회 모두에 현재 기관 조건을 건다")
    void summaryQueryAppliesInstitutionConditionToViewAndDistinctPatientSubquery() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getSummary(from, to);

        // then
        verify(jdbc).queryForObject(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("일별 조회도 뷰와 하위조회 모두에 현재 기관 조건을 건다")
    void dailyQueryAppliesInstitutionConditionToViewAndSubquery() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getDailyStatistics(from, to);

        // then
        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("진료과별 조회도 뷰와 하위조회 모두에 현재 기관 조건을 건다")
    void departmentQueryAppliesInstitutionConditionToViewAndSubquery() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getDepartmentStatistics(from, to);

        // then
        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("현재 기관이 없으면 쿼리를 실행하지 않고 403이다")
    void queriesAreForbiddenAndNotExecutedWithoutCurrentInstitution() {
        // given
        // when
        ForbiddenException summary = assertThrows(ForbiddenException.class, () -> repository.getSummary(from, to));
        ForbiddenException daily = assertThrows(ForbiddenException.class, () -> repository.getDailyStatistics(from, to));
        ForbiddenException department = assertThrows(ForbiddenException.class, () -> repository.getDepartmentStatistics(from, to));

        // then
        assertNotNull(summary);
        assertNotNull(daily);
        assertNotNull(department);
        verify(jdbc, never()).queryForObject(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
        verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    @DisplayName("관리자도 현재 기관이 없으면 403이다")
    void summaryIsForbiddenWithoutCurrentInstitutionEvenForAdmin() {
        // given
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> repository.getSummary(from, to));

        // then
        assertNotNull(thrown);
    }
}
