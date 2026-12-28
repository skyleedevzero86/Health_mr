package com.sleekydz86.finance.payment.statistics;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDeadline;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.config.PaymentClickHouseStatisticsProperties;
import com.sleekydz86.finance.payment.controller.PaymentAnalyticsStatisticsController;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.web.PaymentStatisticsDeadlineFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PaymentStatisticsDeadlineFilterTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);

    private final PaymentClickHouseStatisticsProperties properties = new PaymentClickHouseStatisticsProperties();
    private final PaymentStatisticsDeadlineFilter filter = new PaymentStatisticsDeadlineFilter(properties);

    @ParameterizedTest
    @CsvSource({"/api/payment/analytics/summary,true", "/api/payment/analytics/export/receipts,true",
            "/api/payment/statistics/clickhouse/daily,true", "/api/payment/%61nalytics/summary,true", "/api/payment/statistics/daily,false", "/api/payment/7/complete,false",
            "/api/treatment/analytics/summary,false"})
    @DisplayName("수납 분석 통계의 두 주소에만 제한을 두고 요청이 끝나면 지운다")
    void limitsOnlyPaymentStatistics(String path, boolean limited) throws Exception {
        // given
        properties.setRequestLimit(Duration.ofNanos(1));
        boolean[] exceeded = new boolean[1];

        // when
        filter.doFilter(new MockHttpServletRequest("GET", path), new MockHttpServletResponse(), (request, response) -> {
            try {
                StatisticsDeadline.check();
            } catch (BaseException e) {
                exceeded[0] = true;
            }
        });

        // then
        assertThat(exceeded[0]).isEqualTo(limited);
        StatisticsDeadline.check();
    }

    @ParameterizedTest
    @ValueSource(strings = {"daily", "status", "receipts"})
    @DisplayName("엑셀을 만들다 제한을 넘기면 503 이고 파일과 머리글을 하나도 보내지 않으며 내려받기 감사도 남기지 않는다")
    void sendsNothingWhenExcelIsLate(String kind) {
        // given
        PaymentAnalyticsStatisticsService statistics = mock(PaymentAnalyticsStatisticsService.class);
        AuditService audit = mock(AuditService.class);
        StatisticsResult result = new StatisticsResult(7, new StatisticsReflection(LocalDateTime.of(2026, 12, 28, 0, 46), false));
        when(statistics.currentResult()).thenReturn(result);
        when(statistics.getDailyStatistics(result, DAY, DAY)).thenReturn(List.of());
        when(statistics.getStatusStatistics(result, DAY, DAY)).thenReturn(List.of());
        when(statistics.getReceipts(result, DAY, DAY)).thenReturn(new PaymentReceiptStatisticsResponse(List.of(), 0, 0));
        PaymentAnalyticsStatisticsController controller = new PaymentAnalyticsStatisticsController(statistics, new ExcelExportService() {
            @Override
            public byte[] createExcel(List<String> headers, List<Map<String, Object>> data) {
                try {
                    Thread.sleep(1_500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.createExcel(headers, data);
            }
        }, audit);
        MockHttpServletResponse response = new MockHttpServletResponse();
        properties.setRequestLimit(Duration.ofMillis(300));

        // when
        // then
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("GET", "/api/payment/analytics/export/" + kind), response,
                (request, ignored) -> {
                    switch (kind) {
                        case "daily" -> controller.exportDailyStatistics(1L, DAY, DAY, response);
                        case "status" -> controller.exportStatusStatistics(1L, DAY, DAY, response);
                        default -> controller.exportReceipts(1L, DAY, DAY, response);
                    }
                }))
                .asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE));
        assertThat(response.isCommitted()).isFalse();
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeaderNames()).isEmpty();
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("감사 기록을 남기다 제한을 넘겨도 503 으로 알린다")
    void limitsAuditToo() {
        // given
        PaymentAnalyticsStatisticsService statistics = mock(PaymentAnalyticsStatisticsService.class);
        AuditService audit = mock(AuditService.class);
        when(statistics.currentResult()).thenReturn(new StatisticsResult(7, new StatisticsReflection(LocalDateTime.of(2026, 12, 28, 0, 46), false)));
        when(statistics.getDailyStatistics(any(), any(), any())).thenReturn(List.of());
        doAnswer(call -> {
            Thread.sleep(1_500);
            return null;
        }).when(audit).logAudit(any(), any(), any(), any(), any(), any(), any(), any());
        PaymentAnalyticsStatisticsController controller = new PaymentAnalyticsStatisticsController(statistics, new ExcelExportService(), audit);
        properties.setRequestLimit(Duration.ofMillis(300));

        // when
        // then
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("GET", "/api/payment/analytics/daily"), new MockHttpServletResponse(),
                (request, response) -> controller.getDailyStatistics(1L, DAY, DAY)))
                .asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE));
    }

    @Test
    @DisplayName("제한 시간은 따로 정하지 않으면 30초다")
    void defaultsToThirtySeconds() {
        // given
        // when
        Duration limit = new PaymentClickHouseStatisticsProperties().getRequestLimit();

        // then
        assertThat(limit).isEqualTo(Duration.ofSeconds(30));
    }
}
