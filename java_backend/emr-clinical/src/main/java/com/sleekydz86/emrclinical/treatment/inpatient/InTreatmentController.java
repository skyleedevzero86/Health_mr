package com.sleekydz86.emrclinical.treatment.inpatient;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/treatment/inpatient")
@RequiredArgsConstructor
public class InTreatmentController {

    private final InTreatmentRepository inTreatmentRepository;
    private final AuditService auditService;

    @GetMapping("/treatment/{treatmentId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<InTreatmentEntity> getInTreatmentByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        InTreatmentEntity inTreatment = inTreatmentRepository.findByTreatmentId_TreatmentIdAndInttCd(
                treatmentId, TenantContext.requireTenantId());
        if (inTreatment == null) {
            return ResponseEntity.notFound().build();
        }
        auditService.logRead(userId, "InTreatment", String.valueOf(treatmentId), reason);
        return ResponseEntity.ok(inTreatment);
    }

    @GetMapping("/checkin/{checkInId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<List<InTreatmentEntity>> getInTreatmentsByCheckInId(
            @AuthUser Long userId,
            @PathVariable Long checkInId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<InTreatmentEntity> inTreatments = inTreatmentRepository.findByCheckInEntity_CheckInIdAndInttCd(
                checkInId, TenantContext.requireTenantId());
        auditService.logRead(userId, "InTreatment", "checkin:" + checkInId, reason);
        return ResponseEntity.ok(inTreatments);
    }
}

