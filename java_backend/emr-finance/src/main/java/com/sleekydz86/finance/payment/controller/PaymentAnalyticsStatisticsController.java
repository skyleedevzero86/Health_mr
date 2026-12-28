package com.sleekydz86.finance.payment.controller;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDeadline;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentSummaryResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "수납 분석 통계")
@RestController
@RequestMapping({ "/api/payment/analytics", "/api/payment/statistics/clickhouse" })
@RequiredArgsConstructor
public class PaymentAnalyticsStatisticsController {

    private static final String SOURCE_TABLE = "analytics_payment_daily";
    private static final String BASIS = "수납 등록일 기준";
    private static final String LIMIT_RULE = " 요청이 들어온 뒤 제한 시간인 30초 안에 끝내지 못하면 조회를 중단하고 503 으로 알리며 엑셀 파일은 보내지 않는다.";
    private static final String BILLED_RULE = "날짜는 모두 " + BASIS + "이고 돈을 받아도 바뀌지 않는다. totalAmount 는 청구 총액이며 실제로 받은 돈이 아니다. "
            + "취소하거나 환불한 수납도 들어 있다. 취소한 수납은 cancelledAmount 로 따로 알리고 뺀 값은 validAmount 이다. 환불해도 청구액은 줄지 않는다. 진료비가 나중에 바뀌면 등록일의 금액이 바뀐다. " + StatisticsReflection.RULE + LIMIT_RULE;
    private static final String RECEIPT_TABLE = "analytics_payment_transaction_hourly";
    private static final String RECEIPT_BASIS = "거래일 기준";
    private static final String RECEIPT_RULE = "날짜는 모두 " + RECEIPT_BASIS + "이다. 나눠 받은 돈은 받은 날마다 세고 환불은 돌려준 날에 따로 세며 받은 날의 수납액을 줄이지 않는다. "
            + "0원 완납은 금액에 넣지 않고 완료한 날의 건수로만 센다. 거래 기록이 없는 옛 수납은 금액을 추정하지 않고 recordMissingCount 로 건수만 알린다. 옛 수납을 다시 다룰 때 서버가 짐작해 채운 앞 거래도 금액에 넣지 않고 이 건수에 남긴다. 그 뒤에 실제로 받거나 돌려준 돈은 거래일에 센다. "
            + "청구 통계와 날짜 기준이 달라 하루치를 서로 빼면 맞지 않는다. " + StatisticsReflection.RULE + LIMIT_RULE;
    private static final String UNDECIDED_RULE = "본인 부담금이 정해지지 않은 수납은 미수납에 넣지 않고 상태를 AMOUNT_UNDECIDED 로 적어 따로 센다. "
            + BILLED_RULE;
    private static final String MESSAGE_SUMMARY = "\uACB0\uC81C \uC694\uC57D \uD1B5\uACC4\uB97C \uC870\uD68C\uD588\uC2B5\uB2C8\uB2E4.";
    private static final String MESSAGE_DAILY = "\uC77C\uBCC4 \uACB0\uC81C \uD1B5\uACC4\uB97C \uC870\uD68C\uD588\uC2B5\uB2C8\uB2E4.";
    private static final String MESSAGE_STATUS = "\uACB0\uC81C \uC0C1\uD0DC\uBCC4 \uD1B5\uACC4\uB97C \uC870\uD68C\uD588\uC2B5\uB2C8\uB2E4.";
    private static final String HEADER_DATE = "\uC77C\uC790";
    private static final String HEADER_PAYMENT_COUNT = "\uACB0\uC81C\uAC74\uC218";
    private static final String HEADER_TOTAL_AMOUNT = "청구 총액";
    private static final String HEADER_UNPAID_AMOUNT = "\uBBF8\uC218\uAE08\uC561";
    private static final String HEADER_CANCELLED_AMOUNT = "취소 청구액";
    private static final String HEADER_VALID_AMOUNT = "유효 청구액";
    private static final List<String> RECEIPT_HEADERS = List.of(
            "거래일", "수납 거래 건수", "실제 수납액", "환불 건수", "환불액", "순수납액", "0원 완납 건수");
    private static final String HEADER_PAYMENT_STATUS = "\uACB0\uC81C\uC0C1\uD0DC";

    private final PaymentAnalyticsStatisticsService paymentAnalyticsStatisticsService;
    private final ExcelExportService excelExportService;
    private final AuditService auditService;

    @Operation(summary = "수납 요약 통계 조회", description = BILLED_RULE)
    @GetMapping("/summary")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getSummary(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        ClickHousePaymentSummaryResponse response = paymentAnalyticsStatisticsService.getSummary(result, startDate, endDate);

        recordRead(userId, "PAYMENT_SUMMARY", buildRequestAudit(resolvedStartDate, resolvedEndDate), buildSummaryAudit(response));

        return ResponseEntity.ok(Map.of(
                "message", MESSAGE_SUMMARY,
                "data", response,
                "reflection", result.reflection()));
    }

    @Operation(summary = "일별 수납 통계 조회", description = BILLED_RULE)
    @GetMapping("/daily")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getDailyStatistics(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        List<ClickHouseDailyPaymentStatisticsResponse> response =
                paymentAnalyticsStatisticsService.getDailyStatistics(result, startDate, endDate);

        recordRead(userId, "PAYMENT_DAILY", buildRequestAudit(resolvedStartDate, resolvedEndDate), buildListAudit(response.size()));

        return ResponseEntity.ok(Map.of(
                "message", MESSAGE_DAILY,
                "data", response,
                "reflection", result.reflection()));
    }

    @Operation(summary = "상태별 수납 통계 조회", description = UNDECIDED_RULE)
    @GetMapping("/status")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getStatusStatistics(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        List<ClickHousePaymentStatusStatisticsResponse> response =
                paymentAnalyticsStatisticsService.getStatusStatistics(result, startDate, endDate);

        recordRead(userId, "PAYMENT_STATUS", buildRequestAudit(resolvedStartDate, resolvedEndDate), buildListAudit(response.size()));

        return ResponseEntity.ok(Map.of(
                "message", MESSAGE_STATUS,
                "data", response,
                "reflection", result.reflection()));
    }

    @Operation(summary = "일별 수납 통계 엑셀 내려받기", description = BILLED_RULE)
    @GetMapping("/export/daily")
    @AuthRole({ "STAFF", "ADMIN" })
    public void exportDailyStatistics(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletResponse response) throws IOException {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        List<ClickHouseDailyPaymentStatisticsResponse> statistics =
                paymentAnalyticsStatisticsService.getDailyStatistics(result, startDate, endDate);

        List<String> headers = List.of(HEADER_DATE, HEADER_PAYMENT_COUNT, HEADER_TOTAL_AMOUNT, HEADER_UNPAID_AMOUNT,
                HEADER_CANCELLED_AMOUNT, HEADER_VALID_AMOUNT);
        List<Map<String, Object>> data = new ArrayList<>();
        for (ClickHouseDailyPaymentStatisticsResponse statistic : statistics) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(HEADER_DATE, statistic.getMetricDate());
            row.put(HEADER_PAYMENT_COUNT, statistic.getPaymentCount());
            row.put(HEADER_TOTAL_AMOUNT, statistic.getTotalAmount());
            row.put(HEADER_UNPAID_AMOUNT, statistic.getUnpaidAmount());
            row.put(HEADER_CANCELLED_AMOUNT, statistic.getCancelledAmount());
            row.put(HEADER_VALID_AMOUNT, statistic.getValidAmount());
            data.add(row);
        }
        data.add(Map.of(HEADER_DATE, BASIS + ". " + result.reflection().text()));

        String fileName = buildFilename("payment_analytics_daily", resolvedStartDate, resolvedEndDate);
        sendExcel(headers, data, fileName, response);

        auditService.logAudit(
                userId,
                paymentAnalyticsStatisticsService.getAuditActionType(),
                paymentAnalyticsStatisticsService.getSourceDatabase(),
                "PAYMENT_DAILY_EXPORT",
                buildRequestAudit(resolvedStartDate, resolvedEndDate),
                buildExportAudit(fileName, statistics.size()),
                null,
                null);
    }

    @Operation(summary = "상태별 수납 통계 엑셀 내려받기", description = UNDECIDED_RULE)
    @GetMapping("/export/status")
    @AuthRole({ "STAFF", "ADMIN" })
    public void exportStatusStatistics(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletResponse response) throws IOException {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        List<ClickHousePaymentStatusStatisticsResponse> statistics =
                paymentAnalyticsStatisticsService.getStatusStatistics(result, startDate, endDate);

        List<String> headers = List.of(HEADER_PAYMENT_STATUS, HEADER_PAYMENT_COUNT, HEADER_TOTAL_AMOUNT, HEADER_UNPAID_AMOUNT);
        List<Map<String, Object>> data = new ArrayList<>();
        for (ClickHousePaymentStatusStatisticsResponse statistic : statistics) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(HEADER_PAYMENT_STATUS, statistic.getPaymentStatus());
            row.put(HEADER_PAYMENT_COUNT, statistic.getPaymentCount());
            row.put(HEADER_TOTAL_AMOUNT, statistic.getTotalAmount());
            row.put(HEADER_UNPAID_AMOUNT, statistic.getUnpaidAmount());
            data.add(row);
        }
        data.add(Map.of(HEADER_PAYMENT_STATUS, BASIS + ". " + result.reflection().text()));

        String fileName = buildFilename("payment_analytics_status", resolvedStartDate, resolvedEndDate);
        sendExcel(headers, data, fileName, response);

        auditService.logAudit(
                userId,
                paymentAnalyticsStatisticsService.getAuditActionType(),
                paymentAnalyticsStatisticsService.getSourceDatabase(),
                "PAYMENT_STATUS_EXPORT",
                buildRequestAudit(resolvedStartDate, resolvedEndDate),
                buildExportAudit(fileName, statistics.size()),
                null,
                null);
    }

    @Operation(summary = "실제 수납액과 환불액 조회", description = RECEIPT_RULE)
    @GetMapping("/receipts")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getReceipts(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        PaymentReceiptStatisticsResponse response = paymentAnalyticsStatisticsService.getReceipts(result, startDate, endDate);

        recordRead(userId, "PAYMENT_RECEIPTS", buildRequestAudit(RECEIPT_TABLE, resolvedStartDate, resolvedEndDate), buildListAudit(response.days().size()));

        return ResponseEntity.ok(Map.of(
                "message", "실제 수납액과 환불액을 조회했습니다.",
                "data", response,
                "reflection", result.reflection()));
    }

    @Operation(summary = "실제 수납액과 환불액 엑셀 내려받기", description = RECEIPT_RULE)
    @GetMapping("/export/receipts")
    @AuthRole({ "STAFF", "ADMIN" })
    public void exportReceipts(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletResponse response) throws IOException {
        LocalDate resolvedStartDate = paymentAnalyticsStatisticsService.resolveStartDate(startDate, endDate);
        LocalDate resolvedEndDate = paymentAnalyticsStatisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = paymentAnalyticsStatisticsService.currentResult();
        PaymentReceiptStatisticsResponse receipts = paymentAnalyticsStatisticsService.getReceipts(result, startDate, endDate);

        List<Map<String, Object>> data = new ArrayList<>();
        for (PaymentReceiptStatisticsResponse.Day day : receipts.days()) {
            data.add(receiptRow(day.metricDate(), day.receivedCount(), day.receivedAmount(), day.refundedCount(),
                    day.refundedAmount(), day.getNetAmount(), day.zeroPaidCount()));
        }
        data.add(receiptRow("합계", receipts.getReceivedCount(), receipts.getReceivedAmount(), receipts.getRefundedCount(),
                receipts.getRefundedAmount(), receipts.getNetAmount(), receipts.getZeroPaidCount()));
        data.add(receiptRow(RECEIPT_BASIS + ". " + result.reflection().text()));
        data.add(receiptRow("앞선 거래를 확인할 수 없어 그 금액을 뺀 옛 수납 " + receipts.recordMissingCount()
                + "건. 완료한 때를 모르는 0원 완납 " + receipts.zeroPaidUndatedCount() + "건. 조회 기간과 상관없는 병원 전체 건수"));

        String fileName = buildFilename("payment_receipts", resolvedStartDate, resolvedEndDate);
        sendExcel(RECEIPT_HEADERS, data, fileName, response);

        auditService.logAudit(
                userId,
                paymentAnalyticsStatisticsService.getAuditActionType(),
                paymentAnalyticsStatisticsService.getSourceDatabase(),
                "PAYMENT_RECEIPTS_EXPORT",
                buildRequestAudit(RECEIPT_TABLE, resolvedStartDate, resolvedEndDate),
                buildExportAudit(fileName, receipts.days().size()),
                null,
                null);
    }

    private void recordRead(Long userId, String target, Map<String, Object> request, Map<String, Object> read) {
        StatisticsDeadline.within(() -> {
            auditService.logAudit(userId, paymentAnalyticsStatisticsService.getAuditActionType(),
                    paymentAnalyticsStatisticsService.getSourceDatabase(), target, request, read, null, null);
            return target;
        });
    }

    private void sendExcel(List<String> headers, List<Map<String, Object>> data, String fileName, HttpServletResponse response)
            throws IOException {
        byte[] file = StatisticsDeadline.within(() -> excelExportService.createExcel(headers, data));
        excelExportService.sendExcel(file, fileName, response);
    }

    private static Map<String, Object> receiptRow(Object... values) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index++) {
            row.put(RECEIPT_HEADERS.get(index), values[index]);
        }
        return row;
    }

    private Map<String, Object> buildRequestAudit(LocalDate startDate, LocalDate endDate) {
        return buildRequestAudit(SOURCE_TABLE, startDate, endDate);
    }

    private Map<String, Object> buildRequestAudit(String sourceTable, LocalDate startDate, LocalDate endDate) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("sourceDatabase", paymentAnalyticsStatisticsService.getSourceDatabase());
        request.put("sourceTable", sourceTable);
        request.put("startDate", startDate);
        request.put("endDate", endDate);
        return request;
    }

    private Map<String, Object> buildSummaryAudit(ClickHousePaymentSummaryResponse response) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("paymentCount", response.getPaymentCount());
        summary.put("totalAmount", response.getTotalAmount());
        summary.put("unpaidAmount", response.getUnpaidAmount());
        summary.put("cancelledAmount", response.getCancelledAmount());
        return summary;
    }

    private Map<String, Object> buildListAudit(int rowCount) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("rowCount", rowCount);
        return summary;
    }

    private Map<String, Object> buildExportAudit(String fileName, int rowCount) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("fileName", fileName);
        summary.put("rowCount", rowCount);
        return summary;
    }

    private String buildFilename(String prefix, LocalDate startDate, LocalDate endDate) {
        return prefix + "_" + startDate + "_" + endDate + ".xlsx";
    }
}
