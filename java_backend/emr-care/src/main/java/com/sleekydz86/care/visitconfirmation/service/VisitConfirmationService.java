package com.sleekydz86.care.visitconfirmation.service;

import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationRequest;
import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationResponse;
import com.sleekydz86.care.visitconfirmation.entity.VisitConfirmationEntity;
import com.sleekydz86.care.visitconfirmation.repository.VisitConfirmationRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VisitConfirmationService {

    private static final String AUDIT_ENTITY = "VISIT_CONFIRMATION";

    private final VisitConfirmationRepository confirmationRepository;
    private final TreatmentService treatmentService;
    private final UserMembershipQuery membershipQuery;
    private final AuditService auditService;

    @Transactional
    public VisitConfirmationResponse get(Long userId, Long confirmationId) {
        membershipQuery.requireActor(userId);
        VisitConfirmationEntity confirmation = confirmationRepository
                .findByConfirmationIdAndInttCd(confirmationId, TenantContext.requireTenantId())
                .orElseThrow(VisitConfirmationService::notFound);
        auditService.logRead(userId, AUDIT_ENTITY, String.valueOf(confirmationId), null);
        return VisitConfirmationResponse.from(confirmation);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VisitConfirmationResponse write(Long userId, Long patientNo, VisitConfirmationRequest request) {
        requireDoctor(userId);
        requireVisits(patientNo, userId, request);
        VisitConfirmationEntity saved = confirmationRepository.saveAndFlush(
                VisitConfirmationEntity.write(TenantContext.requireTenantId(), patientNo, userId, request));
        audit(userId, "VISIT_CONFIRMATION_WRITE", saved);
        return VisitConfirmationResponse.from(saved);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VisitConfirmationResponse change(Long userId, Long confirmationId, VisitConfirmationRequest request) {
        VisitConfirmationEntity confirmation = confirmationRepository
                .lockConfirmation(confirmationId, TenantContext.requireTenantId())
                .orElseThrow(VisitConfirmationService::notFound);
        requireDoctor(userId);
        if (!confirmation.getDoctorId().equals(userId)) {
            throw new ForbiddenException("진료확인서는 작성한 의사만 고칠 수 있습니다.");
        }
        if (request.revision() == null || confirmation.getRevision() != request.revision()) {
            throw new DuplicateException("그사이 진료확인서가 바뀌었습니다. 다시 열어 확인해 주세요.");
        }
        requireVisits(confirmation.getPatientNo(), userId, request);
        confirmation.change(request);
        confirmationRepository.saveAndFlush(confirmation);
        audit(userId, "VISIT_CONFIRMATION_CHANGE", confirmation);
        return VisitConfirmationResponse.from(confirmation);
    }

    private void requireDoctor(Long userId) {
        MedicalActGuard.requireClinician();
        membershipQuery.lockMembership(userId, TenantContext.requireTenantId());
        membershipQuery.requireMember(userId);
        if (membershipQuery.lockActiveRole(userId).orElse(null) != RoleType.DOCTOR) {
            throw new ForbiddenException("진료확인서는 이 병원에서 근무하는 의사만 쓸 수 있습니다.");
        }
    }

    private void requireVisits(Long patientNo, Long userId, VisitConfirmationRequest request) {
        if (treatmentService.completedVisits(patientNo, userId, request.visitFrom(), request.visitTo()).isEmpty()) {
            throw new BusinessException("이 기간에 본인이 진료를 마친 기록이 없습니다.");
        }
    }

    private void audit(Long userId, String action, VisitConfirmationEntity confirmation) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(confirmation.getConfirmationId()), null,
                "revision=" + confirmation.getRevision(), null, null);
    }

    public static NotFoundException notFound() {
        return new NotFoundException("진료확인서를 찾을 수 없습니다.");
    }
}
