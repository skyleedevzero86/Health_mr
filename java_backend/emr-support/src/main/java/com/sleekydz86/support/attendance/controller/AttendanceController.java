package com.sleekydz86.support.attendance.controller;

import com.sleekydz86.support.attendance.dto.LeaveCancelRequest;
import com.sleekydz86.support.attendance.service.AttendanceRecordService;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.attendance.dto.AttendanceRecordPageResponse;
import com.sleekydz86.support.attendance.dto.InstitutionAttendanceResponse;
import com.sleekydz86.support.attendance.type.AttendanceType;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.attendance.dto.AttendanceRegisterRequest;
import com.sleekydz86.support.attendance.dto.AttendanceResponse;
import com.sleekydz86.support.attendance.dto.LeaveRegisterRequest;
import com.sleekydz86.support.attendance.dto.LeaveResponse;
import com.sleekydz86.support.attendance.service.AttendanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "근태와 휴진")
@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class AttendanceController {

    private final AttendanceService attendanceService;
    private final StaffStatusService staffStatusService;
    private final AttendanceRecordService attendanceRecordService;

    @Operation(summary = "근태 등록",
            description = "종료 예정은 출근 9시간 뒤이고 최대 24시간이다. 다른 병원에서 근무 중이면 출근할 수 없다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole
    public ResponseEntity<Map<String, Object>> registerAttendance(
            @AuthUser Long userId,
            @Valid @RequestBody AttendanceRegisterRequest request) {
        AttendanceResponse response = attendanceService.registerAttendance(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "근태 등록 성공",
                "data", response
        ));
    }

    @Operation(summary = "근태 상세 조회")
    @GetMapping("/{attendanceId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getAttendance(
            @AuthUser Long userId,
            @PathVariable Long attendanceId) {
        AttendanceResponse response = attendanceService.getAttendance(attendanceId, userId);
        return ResponseEntity.ok(Map.of(
                "message", "근태 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "근태 이력 검색")
    @GetMapping("/records")
    @AuthRole
    public ResponseEntity<AttendanceRecordPageResponse> searchRecords(
            @AuthUser Long actorId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) AttendanceType type,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(attendanceRecordService.search(actorId, userId, type, from, to, page, size));
    }

    @Operation(summary = "병원별 오늘 근무 현황 조회")
    @GetMapping("/institutions/today")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<InstitutionAttendanceResponse>> getInstitutionSummaries() {
        return ResponseEntity.ok(attendanceRecordService.summarizeInstitutions());
    }

    @Operation(summary = "직원들의 오늘 근무 상태 조회")
    @GetMapping("/status/today")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<StaffStatusResponse>> getTodayStaffStatuses(@AuthUser Long userId) {
        return ResponseEntity.ok(staffStatusService.getTodayStatuses(userId));
    }

    @Operation(summary = "내 근무 상태 조회")
    @GetMapping("/status/me")
    @AuthRole
    public ResponseEntity<StaffStatusResponse> getMyStaffStatus(@AuthUser Long userId) {
        return ResponseEntity.ok(staffStatusService.getMyStatus(userId));
    }

    @Operation(summary = "내 근태 조회")
    @GetMapping("/my")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMyAttendances(@AuthUser Long userId) {
        List<AttendanceResponse> responses = attendanceService.getMyAttendances(userId);
        return ResponseEntity.ok(Map.of(
                "message", "내 근태 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "전체 근태 조회")
    @GetMapping("/all")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> getAllAttendances(@AuthUser Long userId) {
        List<AttendanceResponse> responses = attendanceService.getAllAttendances(userId);
        return ResponseEntity.ok(Map.of(
                "message", "전체 근태 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "날짜별 근태 조회")
    @GetMapping("/date")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getAttendancesByDate(
            @AuthUser Long userId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {
        List<AttendanceResponse> responses = attendanceService.getAttendancesByDate(userId, date);
        return ResponseEntity.ok(Map.of(
                "message", "날짜별 근태 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "근태 수정")
    @PutMapping("/{attendanceId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> updateAttendance(
            @AuthUser Long userId,
            @PathVariable Long attendanceId,
            @Valid @RequestBody AttendanceRegisterRequest request) {
        AttendanceResponse response = attendanceService.updateAttendance(attendanceId, userId, request);
        return ResponseEntity.ok(Map.of(
                "message", "근태 수정 성공",
                "data", response
        ));
    }

    @Operation(summary = "휴가와 휴진 신청")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/leave")
    @AuthRole
    public ResponseEntity<Map<String, Object>> registerLeave(
            @AuthUser Long userId,
            @Valid @RequestBody LeaveRegisterRequest request) {
        LeaveResponse response = attendanceService.registerLeave(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "휴가 신청 성공",
                "data", response
        ));
    }

    @Operation(summary = "내 휴가 조회")
    @GetMapping("/leave/my")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMyLeaves(@AuthUser Long userId) {
        List<LeaveResponse> responses = attendanceService.getMyLeaves(userId);
        return ResponseEntity.ok(Map.of(
                "message", "내 휴가 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "전체 휴가 조회",
            description = "LEAVE_APPROVE 권한이 없으면 본인 휴가만 돌려준다")
    @GetMapping("/leave/all")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> getAllLeaves(@AuthUser Long userId) {
        List<LeaveResponse> responses = attendanceService.getAllLeaves(userId);
        return ResponseEntity.ok(Map.of(
                "message", "전체 휴가 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "휴가 승인",
            description = "원무도 LEAVE_APPROVE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/leave/{leaveId}/approve")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> approveLeave(@AuthUser Long actorId, @PathVariable Long leaveId) {
        LeaveResponse response = attendanceService.approveLeave(actorId, leaveId);
        return ResponseEntity.ok(Map.of(
                "message", "휴가 승인 성공",
                "data", response
        ));
    }

    @Operation(summary = "승인한 휴가 취소",
            description = "처리한 사람과 때를 이력으로 남긴다. 원무도 LEAVE_APPROVE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/leave/{leaveId}/cancel")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> cancelLeave(@AuthUser Long actorId, @PathVariable Long leaveId,
                                                           @Valid @RequestBody LeaveCancelRequest request) {
        LeaveResponse response = attendanceService.cancelLeave(actorId, leaveId, request.reason());
        return ResponseEntity.ok(Map.of(
                "message", "휴가 승인 취소 성공",
                "data", response
        ));
    }

    @Operation(summary = "휴가 처리 이력 조회",
            description = "직군과 관계없이 LEAVE_APPROVE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/leave/{leaveId}/history")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> getLeaveHistory(@AuthUser Long actorId, @PathVariable Long leaveId) {
        return ResponseEntity.ok(Map.of(
                "message", "휴가 처리 이력 조회 성공",
                "data", attendanceService.getLeaveHistory(actorId, leaveId)
        ));
    }

    @Operation(summary = "휴가 거절",
            description = "원무도 LEAVE_APPROVE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/leave/{leaveId}/reject")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> rejectLeave(@AuthUser Long actorId, @PathVariable Long leaveId) {
        LeaveResponse response = attendanceService.rejectLeave(actorId, leaveId);
        return ResponseEntity.ok(Map.of(
                "message", "휴가 거절 성공",
                "data", response
        ));
    }
}

