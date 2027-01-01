package com.sleekydz86.emrclinical.treatment.statistics.analytics.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.analytics.service.TreatmentAnalyticsStatisticsService;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Tag(name = "진료 분석 통계")
@RestController
@RequestMapping("/api/treatment/analytics")
@RequiredArgsConstructor
public class TreatmentAnalyticsDocumentController {

    private static final String RULE = "엑셀이나 PDF 나 한글이나 워드 문서로 준다. 진료 건수와 환자 수와 총 진료비는 취소된 진료를 빼고 센다. "
            + "누가 받았는지 기록을 남긴다. " + StatisticsReflection.RULE;
    private static final String FORMAT_RULE = "xlsx, pdf, hwp, docx 가운데 하나";
    private static final List<DocumentColumn> COUNTS = List.of(DocumentColumn.right("연환자수", 24), DocumentColumn.right("실환자수", 24),
            DocumentColumn.right("진료건수", 24), DocumentColumn.right("총진료비", 34));

    private final TreatmentAnalyticsStatisticsService statisticsService;
    private final DocumentExporter documentExporter;
    private final AuditService auditService;

    private record Period(LocalDate start, LocalDate end) {
    }

    @Operation(summary = "일별 진료 통계 문서 내려받기", description = RULE)
    @GetMapping("/daily/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public void daily(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        StatisticsReflection reflection = statisticsService.reflection();
        List<List<DocumentCell>> rows = statisticsService.getDailyStatistics(startDate, endDate).stream()
                .map(row -> cells(String.valueOf(row.getMetricDate()), row.getVisitPatientCount(), row.getUniquePatientCount(),
                        row.getTreatmentCount(), row.getTotalMedicalFee())).toList();
        send(userId, "TREATMENT_DAILY_EXPORT", "일별 진료 통계", DocumentColumn.center("일자", 34), rows, reflection,
                period(startDate, endDate), chosen, response);
    }

    @Operation(summary = "진료과별 진료 통계 문서 내려받기", description = RULE)
    @GetMapping("/departments/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public void departments(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        StatisticsReflection reflection = statisticsService.reflection();
        List<List<DocumentCell>> rows = statisticsService.getDepartmentStatistics(startDate, endDate).stream()
                .map(row -> cells(row.getDepartmentName(), row.getVisitPatientCount(), row.getUniquePatientCount(),
                        row.getTreatmentCount(), row.getTotalMedicalFee())).toList();
        send(userId, "TREATMENT_DEPARTMENT_EXPORT", "진료과별 진료 통계", DocumentColumn.center("진료과", 34), rows, reflection,
                period(startDate, endDate), chosen, response);
    }

    private Period period(LocalDate startDate, LocalDate endDate) {
        return new Period(statisticsService.resolveStartDate(startDate, endDate), statisticsService.resolveEndDate(startDate, endDate));
    }

    private static List<DocumentCell> cells(String label, Number visits, Number patients, Number treatments, Number fee) {
        return List.of(DocumentCell.text(label), DocumentCell.number(visits), DocumentCell.number(patients),
                DocumentCell.number(treatments), DocumentCell.number(fee));
    }

    private void send(Long userId, String target, String title, DocumentColumn first, List<List<DocumentCell>> rows,
                      StatisticsReflection reflection, Period period, DocumentFormat format, HttpServletResponse response) throws IOException {
        List<DocumentColumn> columns = new ArrayList<>(List.of(first));
        columns.addAll(COUNTS);
        DocumentTable table = new DocumentTable(title, "조회 기간: " + period.start() + " ~ " + period.end() + "      " + reflection.text(),
                "[단위: 명, 건, 원]", columns, rows, null, null);
        String fileName = title.replace(" ", "") + "_" + period.start() + "_" + period.end();
        byte[] content = documentExporter.write(table, format);
        auditService.logAudit(userId, statisticsService.getAuditActionType(), statisticsService.getSourceDatabase(), target,
                Map.of("startDate", period.start(), "endDate", period.end()),
                Map.of("fileName", fileName + "." + format.extension(), "rowCount", rows.size()), null, null);
        documentExporter.send(content, format, fileName, response);
    }
}
