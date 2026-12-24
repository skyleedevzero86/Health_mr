package com.sleekydz86.emrclinical.treatment.emergency;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Tag(name = "응급 진료")
@RestController
@RequestMapping("/api/treatment/emergency")
@RequiredArgsConstructor
public class EmergencyTreatmentController {

    private final EmergencyTreatmentRepository emergencyTreatmentRepository;
    private final AuditService auditService;

    @Operation(summary = "진료의 응급 진료 정보 조회")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<EmergencyTreatmentEntity> getEmergencyTreatmentByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        EmergencyTreatmentEntity emergencyTreatment = emergencyTreatmentRepository.findByTreatmentId_TreatmentIdAndInttCd(
                treatmentId, TenantContext.requireTenantId());
        if (emergencyTreatment == null) {
            return ResponseEntity.notFound().build();
        }
        auditService.logRead(userId, "EmergencyTreatment", String.valueOf(treatmentId), reason);
        return ResponseEntity.ok(emergencyTreatment);
    }

    @Operation(summary = "접수의 응급 진료 정보 조회")
    @GetMapping("/checkin/{checkInId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<List<EmergencyTreatmentEntity>> getEmergencyTreatmentsByCheckInId(
            @AuthUser Long userId,
            @PathVariable Long checkInId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<EmergencyTreatmentEntity> emergencyTreatments = emergencyTreatmentRepository.findByCheckInEntity_CheckInIdAndInttCd(
                checkInId, TenantContext.requireTenantId());
        auditService.logRead(userId, "EmergencyTreatment", "checkin:" + checkInId, reason);
        return ResponseEntity.ok(emergencyTreatments);
    }
}

