package com.sleekydz86.support.statistics.report;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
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

@Tag(name = "병원 업무 보고")
@RestController
@RequestMapping("/api/statistics/business-report")
@RequiredArgsConstructor
public class BusinessReportController {

    private static final String UNIT_RULE = "DAILY 는 하루의 09시부터 18시까지 접수를 센다. PERIOD 는 최대 7일이고 MONTHLY 는 한 달이고 YEARLY 는 한 해다";
    private static final String RULE = UNIT_RULE + ". " + StatisticsReflection.RULE;
    private static final String FORMAT_RULE = "xlsx, pdf, hwp, docx 가운데 하나";

    private final BusinessReportService reportService;
    private final DocumentExporter documentExporter;

    @Operation(summary = "병원 업무 보고 조회", description = "진료과별 접수와 처리 결과를 준다. 의사 통계는 넣지 않는다. " + RULE)
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public BusinessReportResponse report(
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return reportService.report(StatisticsUnit.of(unit), startDate, endDate);
    }

    @Operation(summary = "의사 통계가 든 병원 업무 보고 조회",
            description = "업무 보고에 의사마다 근무 시간과 진료 건수와 진료 시간과 평균 대기를 더한다. 원무 직원은 볼 수 없다. " + RULE)
    @GetMapping("/doctors")
    @AuthRole({ "DOCTOR", "ADMIN" })
    public BusinessReportResponse reportWithDoctors(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return reportService.reportWithDoctors(userId, StatisticsUnit.of(unit), startDate, endDate);
    }

    @Operation(summary = "병원 업무 보고 문서 내려받기",
            description = "표와 그래프가 든 업무 보고를 A4 한 장에 맞춘 엑셀이나 PDF 나 한글이나 워드 문서로 준다. 의사 통계는 넣지 않는다. " + RULE)
    @GetMapping("/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public void document(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        send(userId, unit, startDate, endDate, false, format, response);
    }

    @Operation(summary = "의사 통계가 든 병원 업무 보고 문서 내려받기",
            description = "표와 그래프와 의사 통계가 든 업무 보고를 A4 한 장에 맞춘 엑셀이나 PDF 나 한글이나 워드 문서로 준다. 원무 직원은 받을 수 없다. " + RULE)
    @GetMapping("/doctors/document")
    @AuthRole({ "DOCTOR", "ADMIN" })
    public void documentWithDoctors(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        send(userId, unit, startDate, endDate, true, format, response);
    }

    private void send(Long userId, String unit, LocalDate startDate, LocalDate endDate, boolean doctors, String format,
                      HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        documentExporter.send(reportService.document(userId, StatisticsUnit.of(unit), startDate, endDate, doctors, chosen), chosen,
                "병원업무보고_" + startDate + "_" + endDate, response);
    }
}
