package com.sleekydz86.domain.patient.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.patient.dto.*;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.type.RoleType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.stream.Collectors;

@Tag(name = "환자")
@RestController
@RequestMapping("/api/patient")
@RequiredArgsConstructor
public class PatientController {

    private final PatientService patientService;

    @Operation(summary = "환자 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "ADMIN"})
    public ResponseEntity<PatientDetailResponse> registerPatient(
            @AuthUser Long actorId,
            @Valid @RequestBody PatientRegisterRequest request) {
        PatientEntity patient = patientService.registerPatient(actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(PatientDetailResponse.from(patient));
    }

    @Operation(summary = "중복이 의심되는 환자 조회")
    @GetMapping("/{patientNo}/duplicates")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientDuplicateResponse>> duplicatePatients(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(patientService.readDuplicateCandidates(userId, patientNo, reason));
    }

    @Operation(summary = "이름으로 환자 검색")
    @PostMapping("/search")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientSearchResponse>> searchPatient(
            @AuthUser Long userId,
            @RequestParam("patientName") String patientName,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PatientEntity> patients = patientService.readPatientsByName(userId, patientName, reason);
        List<PatientSearchResponse> response = patients.stream()
                .map(PatientSearchResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "여러 조건으로 환자 검색")
    @PostMapping("/search/advanced")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientSearchResponse>> searchPatients(
            @AuthUser Long userId,
            @Valid @RequestBody PatientSearchRequest request,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PatientEntity> patients = patientService.readPatientsByCriteria(userId, request, reason);
        List<PatientSearchResponse> response = patients.stream()
                .map(PatientSearchResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "환자 상세 조회",
            description = "환자 번호를 본문이 아닌 조회 값으로 보내는 이전 방식이다")
    @PostMapping("/detail")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<PatientDetailResponse> detailPatient(
            @AuthUser Long userId,
            @RequestParam("patientNo") Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        PatientEntity patient = patientService.readPatientWithAudit(userId, patientNo, reason);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @Operation(summary = "환자 상세 조회")
    @GetMapping("/{patientNo}")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<PatientDetailResponse> getPatientByNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        PatientEntity patient = patientService.readPatientWithAudit(userId, patientNo, reason);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @Operation(summary = "환자 목록 조회")
    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Page<PatientListResponse>> getAllPatients(
            @AuthUser Long userId,
            @PageableDefault(size = 20, sort = "patientLastVisit") Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<PatientEntity> patients = patientService.readAllPatients(userId, pageable, reason);
        Page<PatientListResponse> response = patients.map(PatientListResponse::from);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "환자 정보 수정")
    @PutMapping("/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "ADMIN"})
    public ResponseEntity<PatientDetailResponse> updatePatient(
            @AuthUser Long actorId,
            @PathVariable Long patientNo,
            @Valid @RequestBody PatientUpdateRequest request) {
        PatientEntity patient = patientService.updatePatient(actorId, patientNo, request);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @Operation(summary = "환자 삭제")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @DeleteMapping("/{patientNo}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> deletePatient(@AuthUser Long actorId, @PathVariable Long patientNo) {
        patientService.deletePatient(actorId, patientNo);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "최근 내원 환자 조회")
    @GetMapping("/recent")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientListResponse>> getRecentPatients(
            @AuthUser Long userId,
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PatientEntity> patients = patientService.readRecentPatients(userId, days, reason);
        List<PatientListResponse> response = patients.stream()
                .map(PatientListResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }
}

