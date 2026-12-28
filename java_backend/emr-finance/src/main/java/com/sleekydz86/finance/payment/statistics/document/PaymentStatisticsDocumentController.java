package com.sleekydz86.finance.payment.statistics.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDeadline;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Tag(name = "수납 분석 통계")
@RestController
@RequestMapping("/api/payment/analytics")
@RequiredArgsConstructor
public class PaymentStatisticsDocumentController {

    private static final String AUDIT_TARGET = "PAYMENT_DOCUMENT_EXPORT";
    private static final String SOURCE_TABLES = "analytics_payment_daily, analytics_payment_transaction_hourly";

    private final PaymentAnalyticsStatisticsService statisticsService;
    private final DocumentExporter documentExporter;
    private final AuditService auditService;

    @Operation(summary = "수납 통계 문서 내려받기",
            description = "청구와 실제 수납과 환불을 날짜마다 한 줄로 적고 상태별 그래프를 넣어 엑셀이나 PDF 나 한글이나 워드 문서로 준다. "
                    + "청구는 수납 등록일 기준이고 수납과 환불은 거래일 기준이라 같은 날의 금액을 서로 빼면 맞지 않는다. " + StatisticsReflection.RULE
                    + " 요청이 들어온 뒤 제한 시간인 30초 안에 끝내지 못하면 중단하고 503 으로 알리며 문서는 보내지 않는다.")
    @GetMapping("/document")
    @AuthRole({ "STAFF", "ADMIN" })
    public void document(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "xlsx, pdf, hwp, docx 가운데 하나") @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        LocalDate start = statisticsService.resolveStartDate(startDate, endDate);
        LocalDate end = statisticsService.resolveEndDate(startDate, endDate);
        StatisticsResult result = statisticsService.currentResult();
        DocumentReport report = PaymentStatisticsDocument.of(start, end, result.reflection().text(),
                statisticsService.getDailyStatistics(result, start, end),
                statisticsService.getStatusStatistics(result, start, end),
                statisticsService.getReceipts(result, start, end));
        byte[] content = StatisticsDeadline.within(() -> write(report, chosen));
        String fileName = PaymentStatisticsDocument.TITLE.replace(" ", "") + "_" + start + "_" + end;
        StatisticsDeadline.within(() -> {
            auditService.logAudit(userId, statisticsService.getAuditActionType(), statisticsService.getSourceDatabase(),
                    AUDIT_TARGET, request(start, end), Map.of("fileName", fileName + "." + chosen.extension()), null, null);
            return AUDIT_TARGET;
        });
        documentExporter.send(content, chosen, fileName, response);
    }

    private byte[] write(DocumentReport report, DocumentFormat format) {
        try {
            return documentExporter.write(report, format);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, Object> request(LocalDate startDate, LocalDate endDate) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("sourceDatabase", statisticsService.getSourceDatabase());
        request.put("sourceTable", SOURCE_TABLES);
        request.put("startDate", startDate);
        request.put("endDate", endDate);
        return request;
    }
}
