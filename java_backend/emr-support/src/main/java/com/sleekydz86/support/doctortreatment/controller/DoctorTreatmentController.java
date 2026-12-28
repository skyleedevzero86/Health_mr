package com.sleekydz86.support.doctortreatment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentRegisterRequest;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentResponse;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentStatisticsResponse;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentUpdateRequest;
import com.sleekydz86.support.doctortreatment.service.DoctorTreatmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "의사 진료 일정")
@RestController
@RequestMapping("/api/schedule")
@RequiredArgsConstructor
public class DoctorTreatmentController {

    private static final String READ_RULE = "누가 봤는지 조회 기록을 남기며 기록을 남기지 못하면 자료를 주지 않는다.";
    private static final String REASON = "조회 사유. 적지 않아도 되며 200자까지 적는다";

    private final DoctorTreatmentService doctorTreatmentService;


    @Operation(summary = "의사 진료 일정 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"DOCTOR", "STAFF"})
    public ResponseEntity<Map<String, Object>> registerDoctorTreatment(
            @RequestBody DoctorTreatmentRegisterRequest request) {
        DoctorTreatmentResponse response = doctorTreatmentService.registerDoctorTreatment(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "의사 진료 시간 등록 성공",
                "data", response
        ));
    }

    @Operation(summary = "의사 진료 일정 상세 조회", description = READ_RULE)
    @GetMapping("/{doctorTreatmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getDoctorTreatment(
            @AuthUser Long readerId,
            @PathVariable Long doctorTreatmentId,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        DoctorTreatmentResponse response = doctorTreatmentService.readDoctorTreatment(readerId, doctorTreatmentId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "의사 진료 정보 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "의사의 진료 일정 조회", description = READ_RULE)
    @GetMapping("/doctor/{userId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getDoctorTreatmentsByDoctor(
            @AuthUser Long readerId,
            @PathVariable Long userId,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        List<DoctorTreatmentResponse> responses = doctorTreatmentService.readDoctorTreatmentsByDoctor(readerId, userId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "의사별 진료 목록 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "환자의 진료 일정 조회", description = READ_RULE)
    @GetMapping("/patient/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getDoctorTreatmentsByPatient(
            @AuthUser Long readerId,
            @PathVariable Long patientNo,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        List<DoctorTreatmentResponse> responses = doctorTreatmentService.readDoctorTreatmentsByPatient(readerId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "환자별 진료 목록 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "의사의 기간별 진료 일정 조회", description = READ_RULE)
    @GetMapping("/doctor/{userId}/period")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getDoctorTreatmentsByPeriod(
            @AuthUser Long readerId,
            @PathVariable Long userId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime start,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime end,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        List<DoctorTreatmentResponse> responses = doctorTreatmentService
                .readDoctorTreatmentsByPeriod(readerId, userId, start, end, reason);
        return ResponseEntity.ok(Map.of(
                "message", "의사별 기간별 진료 목록 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "의사 진료 일정 수정")
    @PutMapping("/{doctorTreatmentId}")
    @AuthRole(roles = {"DOCTOR", "STAFF"})
    public ResponseEntity<Map<String, Object>> updateDoctorTreatment(
            @PathVariable Long doctorTreatmentId,
            @RequestBody DoctorTreatmentUpdateRequest request) {
        DoctorTreatmentResponse response = doctorTreatmentService
                .updateDoctorTreatment(doctorTreatmentId, request);
        return ResponseEntity.ok(Map.of(
                "message", "의사 진료 정보 수정 성공",
                "data", response
        ));
    }

    @Operation(summary = "의사 진료 일정 삭제")
    @DeleteMapping("/{doctorTreatmentId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> deleteDoctorTreatment(
            @PathVariable Long doctorTreatmentId) {
        doctorTreatmentService.deleteDoctorTreatment(doctorTreatmentId);
        return ResponseEntity.ok(Map.of(
                "message", "의사 진료 정보 삭제 성공"
        ));
    }

    @Operation(summary = "의사의 진료 일정 통계 조회")
    @GetMapping("/doctor/{userId}/statistics")
    @AuthRole(roles = {"DOCTOR", "STAFF"})
    public ResponseEntity<Map<String, Object>> getDoctorTreatmentStatistics(
            @PathVariable Long userId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime start,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime end) {
        DoctorTreatmentStatisticsResponse response = doctorTreatmentService
                .getDoctorTreatmentStatistics(userId, start, end);
        return ResponseEntity.ok(Map.of(
                "message", "의사별 진료 통계 조회 성공",
                "data", response
        ));
    }
}

