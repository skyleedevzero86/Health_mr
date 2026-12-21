package com.sleekydz86.emrclinical.treatment.statistics;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.statistics.mysql.repository.MySqlTreatmentStatisticsRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void 요약_조회는_뷰와_고유환자_하위조회_모두에_현재_기관_조건을_건다() {
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        repository.getSummary(from, to);

        verify(jdbc).queryForObject(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 일별_조회도_뷰와_하위조회_모두에_현재_기관_조건을_건다() {
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        repository.getDailyStatistics(from, to);

        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 진료과별_조회도_뷰와_하위조회_모두에_현재_기관_조건을_건다() {
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        repository.getDepartmentStatistics(from, to);

        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 현재_기관이_없으면_쿼리를_실행하지_않고_403이다() {
        assertThrows(ForbiddenException.class, () -> repository.getSummary(from, to));
        assertThrows(ForbiddenException.class, () -> repository.getDailyStatistics(from, to));
        assertThrows(ForbiddenException.class, () -> repository.getDepartmentStatistics(from, to));

        verify(jdbc, never()).queryForObject(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
        verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void 관리자도_현재_기관이_없으면_403이다() {
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> repository.getSummary(from, to));
    }
}
