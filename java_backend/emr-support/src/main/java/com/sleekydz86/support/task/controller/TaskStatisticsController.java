package com.sleekydz86.support.task.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse;
import com.sleekydz86.support.task.service.TaskStatisticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "업무 통계")
@RestController
@RequestMapping("/api/tasks/statistics")
@RequiredArgsConstructor
public class TaskStatisticsController {

    private final TaskStatisticsService statisticsService;

    @Operation(summary = "업무 통계 조회")
    @GetMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskStatisticsResponse statistics(@AuthUser Long userId,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return statisticsService.statistics(userId, from, to);
    }
}
