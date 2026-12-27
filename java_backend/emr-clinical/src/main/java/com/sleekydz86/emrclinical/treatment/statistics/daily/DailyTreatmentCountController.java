package com.sleekydz86.emrclinical.treatment.statistics.daily;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "하루 진료 건수")
@RestController
@RequestMapping("/api/treatment/daily-counts")
@RequiredArgsConstructor
public class DailyTreatmentCountController {

    private final DailyTreatmentCountService countService;

    @Operation(summary = "하루 진료 건수 조회",
            description = "그날 등록한 진료를 상태마다 센다. 홈의 오늘 접수와 진료에 쓴다. " + StatisticsReflection.RULE)
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public DailyTreatmentCountResponse count(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return countService.count(date);
    }
}
