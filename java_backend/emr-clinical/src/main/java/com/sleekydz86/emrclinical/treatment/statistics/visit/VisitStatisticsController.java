package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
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

@Tag(name = "진료 통계")
@RestController
@RequestMapping("/api/treatment/visit-statistics")
@RequiredArgsConstructor
public class VisitStatisticsController {

    private static final String UNIT_RULE = "DAILY 는 하루를 09시부터 18시까지 시간마다 센다. PERIOD 는 최대 7일을 날짜마다 센다. "
            + "MONTHLY 는 한 달을 날짜마다 세고 YEARLY 는 한 해를 달마다 센다";
    private static final String RULE = UNIT_RULE + ". " + StatisticsReflection.RULE;
    private static final String FORMAT_RULE = "xlsx, pdf, hwp, docx 가운데 하나";

    private final VisitStatisticsService statisticsService;
    private final DocumentExporter documentExporter;

    @Operation(summary = "진료 통계 조회",
            description = "접수를 기준으로 진료 완료와 미완료와 취소를 센다. 아직 오지 않은 날은 넣지 않는다. " + RULE)
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public VisitStatisticsResponse statistics(
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "진료과 이름. 비우면 전체") @RequestParam(required = false) String department) {
        return statisticsService.statistics(StatisticsUnit.of(unit), startDate, endDate, department);
    }

    @Operation(summary = "의사별 진료 통계 조회",
            description = "의사마다 한 줄로 센다. 원무 직원은 볼 수 없다. " + RULE)
    @GetMapping("/doctors")
    @AuthRole({ "DOCTOR", "ADMIN" })
    public VisitDoctorStatisticsResponse doctors(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "진료과 이름. 비우면 전체") @RequestParam(required = false) String department) {
        return statisticsService.doctors(userId, StatisticsUnit.of(unit), startDate, endDate, department);
    }

    @Operation(summary = "진료 통계 문서 내려받기",
            description = "진료 통계를 A4 한 장에 맞춘 엑셀이나 PDF 나 한글이나 워드 문서로 준다. " + RULE)
    @GetMapping("/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public void document(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "진료과 이름. 비우면 전체") @RequestParam(required = false) String department,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        DocumentTable table = statisticsService.document(userId, StatisticsUnit.of(unit), startDate, endDate, department, chosen);
        documentExporter.send(DocumentReport.onePage(table), chosen, "진료통계_" + startDate + "_" + endDate, response);
    }

    @Operation(summary = "의사별 진료 통계 문서 내려받기",
            description = "의사별 진료 통계를 A4 한 장에 맞춘 엑셀이나 PDF 나 한글이나 워드 문서로 준다. 원무 직원은 받을 수 없다. " + RULE)
    @GetMapping("/doctors/document")
    @AuthRole({ "DOCTOR", "ADMIN" })
    public void doctorDocument(
            @AuthUser Long userId,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "진료과 이름. 비우면 전체") @RequestParam(required = false) String department,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        DocumentTable table = statisticsService.doctorDocument(userId, StatisticsUnit.of(unit), startDate, endDate, department, chosen);
        documentExporter.send(DocumentReport.onePage(table), chosen, "의사별진료통계_" + startDate + "_" + endDate, response);
    }
}
