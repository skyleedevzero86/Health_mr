package com.sleekydz86.emrclinical.audit.analytics.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.audit.analytics.service.ReadAuditAnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

@RestController
@Profile("clickhouse")
@ConditionalOnProperty(name = "audit.analytics.read.institution-scoped", havingValue = "true")
@RequestMapping("/api/audit/analytics/reads")
@RequiredArgsConstructor
public class ReadAuditAnalyticsController {

    private final ReadAuditAnalyticsService service;

    @GetMapping("/daily")
    @AuthRole({ "ADMIN" })
    public ResponseEntity<Map<String, Object>> getDaily(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ResponseEntity.ok(Map.of(
                "message", "일별 조회 기록 통계를 조회했습니다.",
                "data", service.getDaily(startDate, endDate)));
    }

    @GetMapping("/users")
    @AuthRole({ "ADMIN" })
    public ResponseEntity<Map<String, Object>> getTopUsers(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(Map.of(
                "message", "직원별 조회 기록 통계를 조회했습니다.",
                "data", service.getTopUsers(startDate, endDate, limit)));
    }
}
