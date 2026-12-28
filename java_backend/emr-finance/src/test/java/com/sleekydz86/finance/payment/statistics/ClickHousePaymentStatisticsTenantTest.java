package com.sleekydz86.finance.payment.statistics;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentSummaryResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.repository.ClickHousePaymentStatisticsRepository;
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
import static org.mockito.Mockito.when;

class ClickHousePaymentStatisticsTenantTest {

    private static final StatisticsResult RESULT = new StatisticsResult(7, new StatisticsReflection(java.time.LocalDateTime.of(2026, 12, 28, 0, 46), false));

    private NamedParameterJdbcTemplate jdbc;
    private ClickHousePaymentStatisticsRepository repository;
    private final LocalDate from = LocalDate.of(2026, 12, 1);
    private final LocalDate to = LocalDate.of(2026, 12, 21);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.clear();
        jdbc = mock(NamedParameterJdbcTemplate.class);
        repository = new ClickHousePaymentStatisticsRepository(new StatisticsDatabase(jdbc, mock(javax.sql.DataSource.class), mock(com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResultUses.class)));
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of(ClickHousePaymentSummaryResponse.builder().build()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void actAs(String institution) {
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    private void assertScoped(ArgumentCaptor<String> sql, ArgumentCaptor<SqlParameterSource> params) {
        int tables = sql.getValue().split("FROM ", -1).length - 1;
        int conditions = sql.getValue().split("intt_cd = :inttCd", -1).length - 1;
        assertTrue(tables > 0 && conditions == tables, "표 " + tables + "개 기관 조건 " + conditions + "개");
        assertEquals("T001", params.getValue().getValue("inttCd"));
    }

    @Test
    @DisplayName("요약 조회는 현재 기관 조건을 건다")
    @SuppressWarnings("unchecked")
    void summaryQueryAppliesCurrentTenantCondition() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getSummary(RESULT, from, to);

        // then
        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params);
    }

    @Test
    @DisplayName("일별 조회도 현재 기관 조건을 건다")
    @SuppressWarnings("unchecked")
    void dailyQueryAppliesCurrentTenantCondition() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getDailyStatistics(RESULT, from, to);

        // then
        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params);
    }

    @Test
    @DisplayName("상태별 조회도 현재 기관 조건을 건다")
    @SuppressWarnings("unchecked")
    void statusQueryAppliesCurrentTenantCondition() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        // when
        repository.getStatusStatistics(RESULT, from, to);

        // then
        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertScoped(sql, params);
    }

    @Test
    @DisplayName("한 번 정한 결과 번호로 청구와 거래의 모든 표를 읽고 결과를 다시 고르지 않는다")
    @SuppressWarnings("unchecked")
    void readsEveryTableOfTheChosenResult() {
        // given
        actAs("T001");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        List<PaymentReceiptStatisticsResponse> receipts = List.of(new PaymentReceiptStatisticsResponse(List.of(), 0, 0));
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(receipts, receipts, List.of(ClickHousePaymentSummaryResponse.builder().build()));

        // when
        repository.getReceipts(RESULT, from, to);
        repository.getSummary(RESULT, from, to);
        repository.getDailyStatistics(RESULT, from, to);
        repository.getStatusStatistics(RESULT, from, to);

        // then
        verify(jdbc, org.mockito.Mockito.times(5)).query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class));
        List<String> tables = sql.getAllValues().stream()
                .flatMap(query -> java.util.regex.Pattern.compile("FROM (\\S+)").matcher(query).results())
                .map(found -> found.group(1)).distinct().sorted().toList();
        assertEquals(List.of("analytics_payment_daily_r7", "analytics_payment_transaction_hourly_r7"), tables);
    }

    @Test
    @DisplayName("현재 기관이 없으면 쿼리를 실행하지 않고 403이다")
    @SuppressWarnings("unchecked")
    void throwsForbiddenAndRunsNoQueryWithoutCurrentTenant() {
        // given
        LocalDate start = from;

        // when
        ForbiddenException summaryThrown = assertThrows(ForbiddenException.class, () -> repository.getSummary(RESULT, start, to));
        ForbiddenException dailyThrown = assertThrows(ForbiddenException.class, () -> repository.getDailyStatistics(RESULT, start, to));
        ForbiddenException statusThrown = assertThrows(ForbiddenException.class, () -> repository.getStatusStatistics(RESULT, start, to));
        ForbiddenException receiptThrown = assertThrows(ForbiddenException.class, () -> repository.getReceipts(RESULT, start, to));

        // then
        assertNotNull(summaryThrown);
        assertNotNull(dailyThrown);
        assertNotNull(statusThrown);
        assertNotNull(receiptThrown);
        verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    @DisplayName("관리자도 현재 기관이 없으면 403이다")
    void throwsForbiddenForAdminWithoutCurrentTenant() {
        // given
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> repository.getSummary(RESULT, from, to));

        // then
        assertNotNull(thrown);
    }
}
