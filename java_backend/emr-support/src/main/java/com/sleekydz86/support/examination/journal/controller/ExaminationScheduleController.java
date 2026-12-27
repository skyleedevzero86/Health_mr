package com.sleekydz86.support.examination.journal.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.RequestParam;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleUpdateRequest;
import com.sleekydz86.support.examination.journal.service.ExaminationScheduleService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.BaseException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "검사 예약")
@RestController
@RequestMapping("/api/examination/schedule")
@RequiredArgsConstructor
public class ExaminationScheduleController {

    private final ExaminationScheduleService scheduleService;

    @Operation(summary = "검사 예약 등록",
            description = "환자가 진료의 환자와 다르면 400 으로 거절하고 저장하지 않는다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> registerSchedule(@RequestBody ExaminationScheduleRegisterRequest request) {
        try {
            ExaminationScheduleResponse response = scheduleService.registerSchedule(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                    "message", "검사 일정이 등록되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일정 등록 실패",
                    "error", e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사 일정 등록 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 예약 상세 조회")
    @GetMapping("/{scheduleId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getSchedule(
            @AuthUser Long userId,
            @PathVariable Long scheduleId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            ExaminationScheduleResponse response = scheduleService.readSchedule(userId, scheduleId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일정 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "message", "검사 일정 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "환자의 검사 예약 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getSchedulesByPatient(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationScheduleResponse> responses = scheduleService.readSchedulesByPatient(userId, patientNo, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "환자별 검사 일정 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "환자별 검사 일정 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 항목의 예약 조회")
    @GetMapping("/examination/{examinationId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getSchedulesByExamination(
            @AuthUser Long userId,
            @PathVariable Long examinationId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationScheduleResponse> responses = scheduleService.readSchedulesByExamination(userId, examinationId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사별 검사 일정 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사별 검사 일정 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "날짜별 검사 예약 조회")
    @GetMapping("/date/{date}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getSchedulesByDate(
            @AuthUser Long userId,
            @PathVariable LocalDate date,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationScheduleResponse> responses = scheduleService.readSchedulesByDate(userId, date, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "날짜별 검사 일정 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "날짜별 검사 일정 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 예약 수정")
    @PutMapping("/{scheduleId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> updateSchedule(
            @PathVariable Long scheduleId,
            @RequestBody ExaminationScheduleUpdateRequest request) {
        try {
            ExaminationScheduleResponse response = scheduleService.updateSchedule(scheduleId, request);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일정이 수정되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일정 수정 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 예약 삭제")
    @DeleteMapping("/{scheduleId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> deleteSchedule(@AuthUser Long actorId, @PathVariable Long scheduleId, @RequestParam(required = false) String reason) {
        try {
            ExaminationScheduleResponse response = scheduleService.deleteSchedule(actorId, scheduleId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일정이 삭제되었습니다.",
                    "deletedSchedule", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일정 삭제 실패",
                    "error", e.getMessage()
            ));
        }
    }
}

