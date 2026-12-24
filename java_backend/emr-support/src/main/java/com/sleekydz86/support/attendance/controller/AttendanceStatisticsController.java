package com.sleekydz86.support.attendance.controller;

import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.attendance.dto.AttendanceStatisticsResponse;
import com.sleekydz86.support.attendance.service.AttendanceStatisticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.Map;

@Tag(name = "근태 통계")
@RestController
@RequestMapping("/api/attendance/statistics")
@RequiredArgsConstructor
public class AttendanceStatisticsController {

    private final AttendanceStatisticsService attendanceStatisticsService;

    @Operation(summary = "일별 근태 통계 조회",
            description = "직군과 관계없이 STATISTICS_VIEW 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/daily")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getDailyStatistics(
            @AuthUser Long actorId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {
        try {
            AttendanceStatisticsResponse response = attendanceStatisticsService.getDailyStatistics(actorId, date);
            return ResponseEntity.ok(Map.of(
                    "message", "일별 통계 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "일별 통계 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "주별 근태 통계 조회",
            description = "직군과 관계없이 STATISTICS_VIEW 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/weekly")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getWeeklyStatistics(
            @AuthUser Long actorId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        try {
            AttendanceStatisticsResponse response = attendanceStatisticsService.getWeeklyStatistics(actorId, startDate, endDate);
            return ResponseEntity.ok(Map.of(
                    "message", "주별 통계 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "주별 통계 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "월별 근태 통계 조회",
            description = "직군과 관계없이 STATISTICS_VIEW 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/monthly")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMonthlyStatistics(
            @AuthUser Long actorId,
            @RequestParam int year,
            @RequestParam int month) {
        try {
            AttendanceStatisticsResponse response = attendanceStatisticsService.getMonthlyStatistics(actorId, year, month);
            return ResponseEntity.ok(Map.of(
                    "message", "월별 통계 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "월별 통계 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "내 근태 통계 조회")
    @GetMapping("/user")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getUserStatistics(
            @AuthUser Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        try {
            AttendanceStatisticsResponse response = attendanceStatisticsService.getUserStatistics(userId, startDate, endDate);
            return ResponseEntity.ok(Map.of(
                    "message", "사용자별 통계 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "사용자별 통계 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "병원 전체 근태 통계 조회",
            description = "원무도 STATISTICS_VIEW 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/admin")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> getAdminStatistics(
            @AuthUser Long actorId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        try {
            AttendanceStatisticsResponse response = attendanceStatisticsService.getAdminStatistics(actorId, startDate, endDate);
            return ResponseEntity.ok(Map.of(
                    "message", "관리자 통계 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "관리자 통계 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }
}

