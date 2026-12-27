package com.sleekydz86.emrclinical.reservation.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.reservation.dto.ReservationChangeStatisticsResponse;
import com.sleekydz86.emrclinical.reservation.service.ReservationChangeStatisticsService;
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

@Tag(name = "예약 변경 취소 통계")
@RestController
@RequestMapping("/api/reservation/change-statistics")
@RequiredArgsConstructor
public class ReservationChangeStatisticsController {

    private final ReservationChangeStatisticsService statisticsService;

    @Operation(summary = "예약 변경 취소 통계 조회",
            description = "예약한 날마다 전체와 변경과 취소를 센다. 환자 정보는 주지 않는다. 앞으로 올 날도 고를 수 있다. " + StatisticsReflection.RULE)
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ReservationChangeStatisticsResponse statistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return statisticsService.statistics(startDate, endDate);
    }
}
