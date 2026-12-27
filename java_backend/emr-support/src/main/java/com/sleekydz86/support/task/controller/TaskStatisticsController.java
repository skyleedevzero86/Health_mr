package com.sleekydz86.support.task.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentPeriod;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse;
import com.sleekydz86.support.task.service.TaskStatisticsService;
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
import java.util.List;

@Tag(name = "업무 통계")
@RestController
@RequestMapping("/api/tasks/statistics")
@RequiredArgsConstructor
public class TaskStatisticsController {

    private final TaskStatisticsService statisticsService;
    private final DocumentExporter documentExporter;

    @Operation(summary = "업무 통계 조회",
            description = "기간 안에 만든 업무와 끝낸 업무를 따로 센다. 최대 92일을 고를 수 있다. " + StatisticsReflection.RULE)
    @GetMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskStatisticsResponse statistics(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return statisticsService.statistics(from, to);
    }

    @Operation(summary = "업무 보고 문서 내려받기",
            description = "날짜마다 신규와 완료 건수를 A4 한 장에 맞춘 엑셀이나 PDF 나 한글이나 워드 문서로 준다. 하루나 최대 7일이나 한 달 전체만 고를 수 있다. "
                    + StatisticsReflection.RULE)
    @GetMapping("/document")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public void document(@Parameter(description = "xlsx, pdf, hwp, docx 가운데 하나") @RequestParam(required = false) String format,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                         HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        DocumentPeriod period = DocumentPeriod.of(startDate, endDate);
        TaskStatisticsResponse statistics = statisticsService.statistics(startDate, endDate);
        DocumentTable table = new DocumentTable(period.name() + " 업무 보고",
                "조회 기간: " + startDate + " ~ " + endDate + "      " + statistics.reflection().text(), "[단위: 건]",
                List.of(DocumentColumn.center("일  자", 40), DocumentColumn.center("신  규", 40), DocumentColumn.center("완  료", 40)),
                statistics.daily().stream()
                        .map(day -> List.of(DocumentCell.text(day.date().toString()), DocumentCell.number(day.created()),
                                DocumentCell.number(day.completed())))
                        .toList(),
                List.of(DocumentCell.TOTAL_LABEL, DocumentCell.number(statistics.created()), DocumentCell.number(statistics.completed())),
                null);
        documentExporter.send(DocumentReport.onePage(table), chosen, period.fileName("업무 보고"), response);
    }
}
