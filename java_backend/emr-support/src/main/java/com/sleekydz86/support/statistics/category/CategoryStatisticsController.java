package com.sleekydz86.support.statistics.category;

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

@Tag(name = "유형별 통계")
@RestController
@RequestMapping("/api/statistics/categories")
@RequiredArgsConstructor
public class CategoryStatisticsController {

    private static final String CATEGORY_RULE = "DEPARTMENT 진료과별 접수. TREATMENT_TYPE 진료 유형별. RESERVATION 예약 상태별. "
            + "EXAMINATION 검사 종류별. PRESCRIPTION 처방 상태별";
    private static final String UNIT_RULE = "DAILY 는 하루를 09시부터 18시까지 시간마다 센다. PERIOD 는 최대 7일을 날짜마다 센다. "
            + "MONTHLY 는 한 달을 날짜마다 세고 YEARLY 는 한 해를 달마다 센다";
    private static final String RULE = UNIT_RULE + ". " + StatisticsReflection.RULE;

    private final CategoryStatisticsService statisticsService;
    private final DocumentExporter documentExporter;

    @Operation(summary = "유형별 통계 조회",
            description = "고른 종류의 건수를 유형마다 나누어 센다. 이름이 10가지를 넘으면 적은 것부터 기타로 묶는다. " + RULE)
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public CategoryStatisticsResponse statistics(
            @Parameter(description = CATEGORY_RULE) @RequestParam(required = false) String category,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return statisticsService.statistics(StatisticsCategory.of(category), StatisticsUnit.of(unit), startDate, endDate);
    }

    @Operation(summary = "유형별 통계 문서 내려받기",
            description = "유형별 통계를 표와 그래프가 든 A4 한 장짜리 엑셀이나 PDF 나 한글이나 워드 문서로 준다. " + RULE)
    @GetMapping("/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    public void document(
            @AuthUser Long userId,
            @Parameter(description = CATEGORY_RULE) @RequestParam(required = false) String category,
            @Parameter(description = UNIT_RULE) @RequestParam(required = false) String unit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "xlsx, pdf, hwp, docx 가운데 하나") @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        StatisticsCategory kind = StatisticsCategory.of(category);
        documentExporter.send(statisticsService.document(userId, kind, StatisticsUnit.of(unit), startDate, endDate, chosen), chosen,
                kind.label().replace(" ", "") + "통계_" + startDate + "_" + endDate, response);
    }
}
