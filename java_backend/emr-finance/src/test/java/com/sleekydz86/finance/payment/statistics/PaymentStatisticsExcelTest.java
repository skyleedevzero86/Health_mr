package com.sleekydz86.finance.payment.statistics;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.controller.PaymentAnalyticsStatisticsController;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentStatisticsExcelTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);

    private static final StatisticsResult RESULT =
            new StatisticsResult(7, new StatisticsReflection(LocalDateTime.of(2026, 12, 28, 0, 46), false));

    private final PaymentAnalyticsStatisticsService statistics = mock(PaymentAnalyticsStatisticsService.class);
    private final PaymentAnalyticsStatisticsController controller = new PaymentAnalyticsStatisticsController(
            statistics, new ExcelExportService(), mock(AuditService.class));

    @BeforeEach
    void setUp() {
        when(statistics.currentResult()).thenReturn(RESULT, new StatisticsResult(8, new StatisticsReflection(LocalDateTime.of(2026, 12, 28, 0, 47), false)));
    }

    @Test
    @DisplayName("일별 엑셀은 청구 총액과 취소 청구액과 둘을 뺀 유효 청구액을 따로 적고 수납 등록일 기준임을 알린다")
    void dailyExcelNamesBilledAmount() throws IOException {
        // given
        when(statistics.getDailyStatistics(RESULT, DAY, DAY)).thenReturn(List.of(ClickHouseDailyPaymentStatisticsResponse.builder()
                .metricDate(DAY).paymentCount(2L).totalAmount(40000L).unpaidAmount(2000L).cancelledAmount(10000L).build()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        controller.exportDailyStatistics(1L, DAY, DAY, response);

        // then
        assertThat(rows(response, 6)).containsExactly(
                List.of("일자", "결제건수", "청구 총액", "미수금액", "취소 청구액", "유효 청구액"),
                List.of("2026-12-27", "2", "40000", "2000", "10000", "30000"),
                List.of("수납 등록일 기준. 2026-12-28 00:46까지 반영", "", "", "", "", ""));
    }

    @Test
    @DisplayName("상태별 엑셀도 금액 칸을 청구 총액으로 적고 수납 등록일 기준임을 알린다")
    void statusExcelNamesBilledAmount() throws IOException {
        // given
        when(statistics.getStatusStatistics(RESULT, DAY, DAY)).thenReturn(List.of(ClickHousePaymentStatusStatisticsResponse.builder()
                .paymentStatus("PAID").paymentCount(1L).totalAmount(30000L).unpaidAmount(0L).build()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        controller.exportStatusStatistics(1L, DAY, DAY, response);

        // then
        assertThat(rows(response, 4)).containsExactly(
                List.of("결제상태", "결제건수", "청구 총액", "미수금액"),
                List.of("PAID", "1", "30000", "0"),
                List.of("수납 등록일 기준. 2026-12-28 00:46까지 반영", "", "", ""));
    }

    @Test
    @DisplayName("거래일 엑셀은 받은 돈과 돌려준 돈을 따로 적고 뺀 값은 0보다 작아도 그대로 적으며 빠진 건수를 알린다")
    void receiptExcelSeparatesReceivedAndRefunded() throws IOException {
        // given
        when(statistics.getReceipts(RESULT, DAY, DAY.plusDays(1))).thenReturn(new PaymentReceiptStatisticsResponse(List.of(
                new PaymentReceiptStatisticsResponse.Day(DAY, 2, 8000, 0, 0, 1),
                new PaymentReceiptStatisticsResponse.Day(DAY.plusDays(1), 1, 1000, 1, 6000, 0)), 3, 4));
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        controller.exportReceipts(1L, DAY, DAY.plusDays(1), response);

        // then
        assertThat(rows(response, 7)).containsExactly(
                List.of("거래일", "수납 거래 건수", "실제 수납액", "환불 건수", "환불액", "순수납액", "0원 완납 건수"),
                List.of("2026-12-27", "2", "8000", "0", "0", "8000", "1"),
                List.of("2026-12-28", "1", "1000", "1", "6000", "-5000", "0"),
                List.of("합계", "3", "9000", "1", "6000", "3000", "1"),
                List.of("거래일 기준. 2026-12-28 00:46까지 반영", "", "", "", "", "", ""),
                List.of("앞선 거래를 확인할 수 없어 그 금액을 뺀 옛 수납 3건. 완료한 때를 모르는 0원 완납 4건. 조회 기간과 상관없는 병원 전체 건수",
                        "", "", "", "", "", ""));
    }

    private static List<List<String>> rows(MockHttpServletResponse response, int columns) throws IOException {
        DataFormatter formatter = new DataFormatter();
        List<List<String>> rows = new ArrayList<>();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            for (Row row : workbook.getSheetAt(0)) {
                List<String> cells = new ArrayList<>();
                for (int index = 0; index < columns; index++) {
                    cells.add(formatter.formatCellValue(row.getCell(index)));
                }
                rows.add(cells);
            }
        }
        return rows;
    }
}
