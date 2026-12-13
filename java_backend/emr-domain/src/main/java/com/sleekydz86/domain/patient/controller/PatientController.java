package com.sleekydz86.domain.patient.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.patient.dto.*;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.type.RoleType;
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

@RestController
@RequestMapping("/api/patient")
@RequiredArgsConstructor
public class PatientController {

    private final PatientService patientService;

    @PostMapping("/register")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "ADMIN"})
    public ResponseEntity<PatientDetailResponse> registerPatient(
            @Valid @RequestBody PatientRegisterRequest request) {
        PatientEntity patient = patientService.registerPatient(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(PatientDetailResponse.from(patient));
    }

    @PostMapping("/search")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientSearchResponse>> searchPatient(
            @RequestParam("patientName") String patientName) {
        List<PatientEntity> patients = patientService.searchPatientsByName(patientName);
        List<PatientSearchResponse> response = patients.stream()
                .map(PatientSearchResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/search/advanced")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientSearchResponse>> searchPatients(
            @Valid @RequestBody PatientSearchRequest request) {
        List<PatientEntity> patients = patientService.searchPatients(request);
        List<PatientSearchResponse> response = patients.stream()
                .map(PatientSearchResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/detail")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<PatientDetailResponse> detailPatient(
            @AuthUser Long userId,
            @RequestParam("patientNo") Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        PatientEntity patient = patientService.readPatientWithAudit(userId, patientNo, reason);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @GetMapping("/{patientNo}")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<PatientDetailResponse> getPatientByNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        PatientEntity patient = patientService.readPatientWithAudit(userId, patientNo, reason);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Page<PatientListResponse>> getAllPatients(
            @PageableDefault(size = 20, sort = "patientLastVisit") Pageable pageable) {
        Page<PatientEntity> patients = patientService.getAllPatients(pageable);
        Page<PatientListResponse> response = patients.map(PatientListResponse::from);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "ADMIN"})
    public ResponseEntity<PatientDetailResponse> updatePatient(
            @PathVariable Long patientNo,
            @Valid @RequestBody PatientUpdateRequest request) {
        PatientEntity patient = patientService.updatePatient(patientNo, request);
        return ResponseEntity.ok(PatientDetailResponse.from(patient));
    }

    @DeleteMapping("/{patientNo}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> deletePatient(@PathVariable Long patientNo) {
        patientService.deletePatient(patientNo);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/recent")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<List<PatientListResponse>> getRecentPatients(
            @RequestParam(defaultValue = "7") int days) {
        List<PatientEntity> patients = patientService.getRecentPatients(days);
        List<PatientListResponse> response = patients.stream()
                .map(PatientListResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }
}

