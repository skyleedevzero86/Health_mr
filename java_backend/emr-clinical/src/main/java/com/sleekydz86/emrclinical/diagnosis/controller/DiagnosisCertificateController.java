package com.sleekydz86.emrclinical.diagnosis.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.RequestParam;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest;
import com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateResponse;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "진단서")
@RestController
@RequestMapping("/api/diagnosis/certificate")
@RequiredArgsConstructor
public class DiagnosisCertificateController {

    private final DiagnosisCertificateService certificateService;

    @Operation(summary = "진단서 발급")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<DiagnosisCertificateResponse> issueCertificate(
            @AuthUser Long userId,
            @Valid @RequestBody DiagnosisCertificateCreateRequest request) {
        DiagnosisCertificateEntity certificate = certificateService.issue(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(DiagnosisCertificateResponse.from(certificate));
    }

    @Operation(summary = "진단서 상세 조회")
    @GetMapping("/{certificateId}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<DiagnosisCertificateResponse> getCertificate(
            @AuthUser Long userId,
            @PathVariable Long certificateId,
            @RequestParam(value = "reason", required = false) String reason) {
        DiagnosisCertificateEntity certificate = certificateService.readById(userId, certificateId, reason);
        return ResponseEntity.ok(DiagnosisCertificateResponse.from(certificate));
    }

    @Operation(summary = "진단서 번호로 조회")
    @GetMapping("/number/{certificateNumber}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<DiagnosisCertificateResponse> getCertificateByNumber(
            @AuthUser Long userId,
            @PathVariable String certificateNumber,
            @RequestParam(value = "reason", required = false) String reason) {
        DiagnosisCertificateEntity certificate = certificateService.readByCertificateNumber(userId, certificateNumber, reason);
        return ResponseEntity.ok(DiagnosisCertificateResponse.from(certificate));
    }

    @Operation(summary = "환자의 진단서 목록 조회")
    @GetMapping("/patient/{patientId}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Page<DiagnosisCertificateResponse>> getCertificatesByPatient(
            @AuthUser Long userId,
            @PathVariable Long patientId,
            @PageableDefault(size = 20, sort = "issuedAt", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<DiagnosisCertificateEntity> certificates = certificateService.readByPatient(userId, patientId, pageable, reason);
        return ResponseEntity.ok(certificates.map(DiagnosisCertificateResponse::from));
    }

    @Operation(summary = "의사가 발급한 진단서 조회")
    @GetMapping("/doctor/{doctorId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Page<DiagnosisCertificateResponse>> getCertificatesByDoctor(
            @AuthUser Long userId,
            @PathVariable Long doctorId,
            @PageableDefault(size = 20, sort = "issuedAt", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<DiagnosisCertificateEntity> certificates = certificateService.readByDoctor(userId, doctorId, pageable, reason);
        return ResponseEntity.ok(certificates.map(DiagnosisCertificateResponse::from));
    }

    @Operation(summary = "진단서 발급 취소")
    @PostMapping("/{certificateId}/revoke")
    @AuthRole({"DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<Void> revokeCertificate(@AuthUser Long actorId, @PathVariable Long certificateId,
                                                  @RequestParam(required = false) String reason) {
        certificateService.revoke(actorId, certificateId, reason);
        return ResponseEntity.ok().build();
    }
}
