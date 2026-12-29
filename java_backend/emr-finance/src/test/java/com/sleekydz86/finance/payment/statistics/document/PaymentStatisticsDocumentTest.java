package com.sleekydz86.finance.payment.statistics.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDeadline;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PaymentStatisticsDocumentTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);
    private static final LocalDate NEXT = DAY.plusDays(1);
    private static final StatisticsResult RESULT =
            new StatisticsResult(7, new StatisticsReflection(LocalDateTime.of(2026, 12, 28, 0, 46), false));

    private static final String FONT_PROPERTY = "consent.pdf.font-path";
    private static final Path CARE_FONT = Path.of("../emr-care/src/main/resources/fonts/NanumGothic-Regular.ttf");

    private static boolean fontSet;

    private final PaymentAnalyticsStatisticsService statistics = mock(PaymentAnalyticsStatisticsService.class);
    private final AuditService auditService = mock(AuditService.class);
    private final PaymentStatisticsDocumentController controller =
            new PaymentStatisticsDocumentController(statistics, new DocumentExporter(), auditService);
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeAll
    static void useFontOfConsentForm() {
        if (System.getProperty(FONT_PROPERTY) == null && Files.exists(CARE_FONT)) {
            System.setProperty(FONT_PROPERTY, CARE_FONT.toAbsolutePath().toString());
            fontSet = true;
        }
    }

    @AfterAll
    static void restoreFont() {
        if (fontSet) {
            System.clearProperty(FONT_PROPERTY);
        }
    }

    @BeforeEach
    void setUp() {
        when(statistics.resolveStartDate(DAY, NEXT)).thenReturn(DAY);
        when(statistics.resolveEndDate(DAY, NEXT)).thenReturn(NEXT);
        when(statistics.getAuditActionType()).thenReturn("CLICKHOUSE_USAGE");
        when(statistics.getSourceDatabase()).thenReturn("CLICKHOUSE");
        when(statistics.currentResult()).thenReturn(RESULT);
        when(statistics.getDailyStatistics(RESULT, DAY, NEXT)).thenReturn(List.of(ClickHouseDailyPaymentStatisticsResponse.builder()
                .metricDate(DAY).paymentCount(2L).totalAmount(40000L).unpaidAmount(2000L).cancelledAmount(10000L).build()));
        when(statistics.getStatusStatistics(RESULT, DAY, NEXT)).thenReturn(List.of(ClickHousePaymentStatusStatisticsResponse.builder()
                .paymentStatus("PAID").paymentCount(2L).totalAmount(40000L).unpaidAmount(2000L).build()));
        when(statistics.getReceipts(RESULT, DAY, NEXT)).thenReturn(new PaymentReceiptStatisticsResponse(
                List.of(new PaymentReceiptStatisticsResponse.Day(NEXT, 1, 1000, 1, 6000, 1)), 3, 0));
    }

    @Test
    @DisplayName("엑셀 문서는 등록일의 청구와 거래일의 수납을 날짜마다 한 줄에 적고 없는 쪽은 0으로 채우며 합계와 빠진 건수를 알린다")
    void writesBilledAndReceivedByDate() throws IOException {
        // given
        String format = "xlsx";

        // when
        controller.document(1L, DAY, NEXT, format, response);

        // then
        List<List<String>> rows = rows();
        assertThat(rows).contains(
                List.of("2026-12-27", "2", "40,000", "10,000", "30,000", "2,000", "0", "0", "0", "0", "0", "0"),
                List.of("2026-12-28", "0", "0", "0", "0", "0", "1", "1,000", "1", "6,000", "-5,000", "1"),
                List.of("합  계", "2", "40,000", "10,000", "30,000", "2,000", "1", "1,000", "1", "6,000", "-5,000", "1"));
        assertThat(rows.stream().flatMap(List::stream)).anyMatch(text -> text.contains("2026-12-28 00:46까지 반영"))
                .anyMatch(text -> text.contains("옛 수납 3건") && text.contains("조회 기간과 상관없는 병원 전체 건수")).noneMatch(text -> text.contains("완료한 때를 모르는"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"xlsx", "pdf", "hwp", "docx"})
    @DisplayName("네 형식 모두 내용이 있는 파일로 주고 누가 받았는지 남긴다")
    void sendsEveryFormatAndRecordsIt(String format) throws IOException {
        // given
        Long userId = 1L;

        // when
        controller.document(userId, DAY, NEXT, format, response);

        // then
        assertThat(response.getContentAsByteArray()).hasSizeGreaterThan(1000);
        assertThat(response.getHeader("Content-Disposition")).contains("2026-12-27_2026-12-28." + format);
        verify(auditService).logAudit(eq(userId), eq("CLICKHOUSE_USAGE"), eq("CLICKHOUSE"), eq("PAYMENT_DOCUMENT_EXPORT"),
                any(), any(), isNull(), isNull());
    }

    @Test
    @DisplayName("자료가 없는 기간도 빈 표로 준다")
    void writesEmptyPeriod() throws IOException {
        // given
        when(statistics.getDailyStatistics(RESULT, DAY, NEXT)).thenReturn(List.of());
        when(statistics.getStatusStatistics(RESULT, DAY, NEXT)).thenReturn(List.of());
        when(statistics.getReceipts(RESULT, DAY, NEXT)).thenReturn(new PaymentReceiptStatisticsResponse(List.of(), 0, 0));

        // when
        controller.document(1L, DAY, NEXT, "xlsx", response);

        // then
        assertThat(rows().stream().flatMap(List::stream)).contains("조회된 내용이 없습니다.");
    }

    @Test
    @DisplayName("모르는 형식은 통계를 읽기 전에 거절한다")
    void rejectsUnknownFormat() {
        // given
        String format = "txt";

        // when then
        assertThatThrownBy(() -> controller.document(1L, DAY, NEXT, format, response)).isInstanceOf(ValidationException.class);
        verifyNoInteractions(statistics, auditService);
    }

    @Test
    @DisplayName("기록을 남기지 못하면 문서를 보내지 않는다")
    void sendsNothingWithoutRecord() {
        // given
        doThrow(new IllegalStateException("기록 실패")).when(auditService)
                .logAudit(any(), any(), any(), any(), any(), any(), any(), any());

        // when then
        assertThatThrownBy(() -> controller.document(1L, DAY, NEXT, "pdf", response)).isInstanceOf(IllegalStateException.class);
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @Test
    @DisplayName("제한 시간이 지나면 문서를 보내지 않고 통계를 쓸 수 없다고 알린다")
    void sendsNothingAfterDeadline() {
        // given
        StatisticsDeadline.start(Duration.ofNanos(1));

        // when then
        try {
            assertThatThrownBy(() -> controller.document(1L, DAY, NEXT, "pdf", response)).isInstanceOf(BaseException.class);
        } finally {
            StatisticsDeadline.clear();
        }
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @Test
    @DisplayName("원무와 관리자만 받을 수 있다")
    void allowsOnlyStaffAndAdmin() throws NoSuchMethodException {
        // given
        AuthRole role = PaymentStatisticsDocumentController.class.getMethod("document", Long.class, LocalDate.class, LocalDate.class,
                String.class, jakarta.servlet.http.HttpServletResponse.class).getAnnotation(AuthRole.class);

        // when
        String[] allowed = role.value();

        // then
        assertThat(allowed).containsExactly("STAFF", "ADMIN");
    }

    private List<List<String>> rows() throws IOException {
        DataFormatter formatter = new DataFormatter();
        List<List<String>> rows = new ArrayList<>();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            for (Row row : workbook.getSheetAt(0)) {
                List<String> cells = new ArrayList<>();
                for (Cell cell : row) {
                    cells.add(formatter.formatCellValue(cell));
                }
                rows.add(cells);
            }
        }
        return rows;
    }
}
