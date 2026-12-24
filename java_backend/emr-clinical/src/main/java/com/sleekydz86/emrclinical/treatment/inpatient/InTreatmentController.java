package com.sleekydz86.emrclinical.treatment.inpatient;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Tag(name = "입원 진료")
@RestController
@RequestMapping("/api/treatment/inpatient")
@RequiredArgsConstructor
public class InTreatmentController {

    private final InTreatmentRepository inTreatmentRepository;
    private final AuditService auditService;

    @Operation(summary = "진료의 입원 진료 정보 조회",
            description = "treatmentId 는 진료 번호이자 입원 기록의 번호이다. 진료 상태와 생성 시각과 수정 시각은 입원 기록이 아니라 진료의 값이다")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<TreatmentResponse> getInTreatmentByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        InTreatmentEntity inTreatment = inTreatmentRepository.findByTreatmentId_TreatmentIdAndInttCd(
                treatmentId, TenantContext.requireTenantId());
        if (inTreatment == null) {
            return ResponseEntity.notFound().build();
        }
        auditService.logRead(userId, "InTreatment", String.valueOf(treatmentId), reason);
        return ResponseEntity.ok(TreatmentResponse.from(inTreatment.getTreatmentId()));
    }

    @Operation(summary = "접수의 입원 진료 정보 조회",
            description = "treatmentId 는 진료 번호이자 입원 기록의 번호이다. 진료 상태와 생성 시각과 수정 시각은 입원 기록이 아니라 진료의 값이다")
    @GetMapping("/checkin/{checkInId}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE" })
    public ResponseEntity<List<TreatmentResponse>> getInTreatmentsByCheckInId(
            @AuthUser Long userId,
            @PathVariable Long checkInId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<InTreatmentEntity> inTreatments = inTreatmentRepository.findByCheckInEntity_CheckInIdAndInttCd(
                checkInId, TenantContext.requireTenantId());
        auditService.logRead(userId, "InTreatment", "checkin:" + checkInId, reason);
        return ResponseEntity.ok(inTreatments.stream()
                .map(treatment -> TreatmentResponse.from(treatment.getTreatmentId())).toList());
    }
}

