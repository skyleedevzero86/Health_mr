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
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class AttendanceController {

    private final AttendanceService attendanceService;
    private final StaffStatusService staffStatusService;
    private final AttendanceRecordService attendanceRecordService;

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

    @GetMapping("/institutions/today")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<InstitutionAttendanceResponse>> getInstitutionSummaries() {
        return ResponseEntity.ok(attendanceRecordService.summarizeInstitutions());
    }

    @GetMapping("/status/today")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<StaffStatusResponse>> getTodayStaffStatuses(@AuthUser Long userId) {
        return ResponseEntity.ok(staffStatusService.getTodayStatuses(userId));
    }

    @GetMapping("/status/me")
    @AuthRole
    public ResponseEntity<StaffStatusResponse> getMyStaffStatus(@AuthUser Long userId) {
        return ResponseEntity.ok(staffStatusService.getMyStatus(userId));
    }

    @GetMapping("/my")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMyAttendances(@AuthUser Long userId) {
        List<AttendanceResponse> responses = attendanceService.getMyAttendances(userId);
        return ResponseEntity.ok(Map.of(
                "message", "내 근태 조회 성공",
                "data", responses
        ));
    }

    @GetMapping("/all")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> getAllAttendances(@AuthUser Long userId) {
        List<AttendanceResponse> responses = attendanceService.getAllAttendances(userId);
        return ResponseEntity.ok(Map.of(
                "message", "전체 근태 조회 성공",
                "data", responses
        ));
    }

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

    @GetMapping("/leave/my")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMyLeaves(@AuthUser Long userId) {
        List<LeaveResponse> responses = attendanceService.getMyLeaves(userId);
        return ResponseEntity.ok(Map.of(
                "message", "내 휴가 조회 성공",
                "data", responses
        ));
    }

    @GetMapping("/leave/all")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> getAllLeaves(@AuthUser Long userId) {
        List<LeaveResponse> responses = attendanceService.getAllLeaves(userId);
        return ResponseEntity.ok(Map.of(
                "message", "전체 휴가 조회 성공",
                "data", responses
        ));
    }

    @PutMapping("/leave/{leaveId}/approve")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> approveLeave(@AuthUser Long actorId, @PathVariable Long leaveId) {
        LeaveResponse response = attendanceService.approveLeave(actorId, leaveId);
        return ResponseEntity.ok(Map.of(
                "message", "휴가 승인 성공",
                "data", response
        ));
    }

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

    @GetMapping("/leave/{leaveId}/history")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> getLeaveHistory(@AuthUser Long actorId, @PathVariable Long leaveId) {
        return ResponseEntity.ok(Map.of(
                "message", "휴가 처리 이력 조회 성공",
                "data", attendanceService.getLeaveHistory(actorId, leaveId)
        ));
    }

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

