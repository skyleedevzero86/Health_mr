package com.sleekydz86.emrclinical.diagnosis.controller;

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

@RestController
@RequestMapping("/api/diagnosis/certificate")
@RequiredArgsConstructor
public class DiagnosisCertificateController {

    private final DiagnosisCertificateService certificateService;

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

    @GetMapping("/{certificateId}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<DiagnosisCertificateResponse> getCertificate(
            @AuthUser Long userId,
            @PathVariable Long certificateId,
            @RequestParam(value = "reason", required = false) String reason) {
        DiagnosisCertificateEntity certificate = certificateService.readById(userId, certificateId, reason);
        return ResponseEntity.ok(DiagnosisCertificateResponse.from(certificate));
    }

    @GetMapping("/number/{certificateNumber}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<DiagnosisCertificateResponse> getCertificateByNumber(
            @AuthUser Long userId,
            @PathVariable String certificateNumber,
            @RequestParam(value = "reason", required = false) String reason) {
        DiagnosisCertificateEntity certificate = certificateService.readByCertificateNumber(userId, certificateNumber, reason);
        return ResponseEntity.ok(DiagnosisCertificateResponse.from(certificate));
    }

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

    @PostMapping("/{certificateId}/revoke")
    @AuthRole({"DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<Void> revokeCertificate(@AuthUser Long actorId, @PathVariable Long certificateId,
                                                  @RequestParam(required = false) String reason) {
        certificateService.revoke(actorId, certificateId, reason);
        return ResponseEntity.ok().build();
    }
}
