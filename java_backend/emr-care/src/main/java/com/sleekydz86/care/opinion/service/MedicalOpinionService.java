package com.sleekydz86.care.opinion.service;

import com.sleekydz86.care.opinion.dto.MedicalOpinionRequest;
import com.sleekydz86.care.opinion.dto.MedicalOpinionResponse;
import com.sleekydz86.care.opinion.entity.MedicalOpinionEntity;
import com.sleekydz86.care.opinion.repository.MedicalOpinionRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class MedicalOpinionService {

    private static final String AUDIT_ENTITY = "MEDICAL_OPINION";

    private final MedicalOpinionRepository opinionRepository;
    private final TreatmentService treatmentService;
    private final UserMembershipQuery membershipQuery;
    private final AuditService auditService;

    @Transactional
    public List<MedicalOpinionResponse> list(Long userId, Long treatmentId) {
        membershipQuery.requireActor(userId);
        treatmentService.getTreatmentById(treatmentId);
        List<MedicalOpinionResponse> opinions = opinionRepository
                .findByInttCdAndTreatmentIdOrderByOpinionIdDesc(TenantContext.requireTenantId(), treatmentId).stream()
                .map(MedicalOpinionResponse::from).toList();
        auditService.logRead(userId, AUDIT_ENTITY, "treatment:" + treatmentId, null);
        return opinions;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MedicalOpinionResponse write(Long userId, Long treatmentId, MedicalOpinionRequest request) {
        TreatmentEntity treatment = lockOwnTreatment(userId, treatmentId);
        MedicalOpinionEntity saved = opinionRepository.saveAndFlush(MedicalOpinionEntity.write(TenantContext.requireTenantId(),
                treatmentId, treatment.getPatientEntity().getPatientNoValue(), userId, request));
        audit(userId, "OPINION_WRITE", saved);
        return MedicalOpinionResponse.from(saved);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MedicalOpinionResponse change(Long userId, Long opinionId, MedicalOpinionRequest request) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        lockOwnTreatment(userId, opinionRepository.findTreatmentId(opinionId, institution).orElseThrow(MedicalOpinionService::notFound));
        MedicalOpinionEntity opinion = opinionRepository.lockOpinion(opinionId, institution).orElseThrow(MedicalOpinionService::notFound);
        if (!opinion.getDoctorId().equals(userId)) {
            throw new ForbiddenException("소견서는 작성한 의사만 고칠 수 있습니다.");
        }
        if (request.revisionNo() == null || opinion.getRevisionNo() != request.revisionNo()) {
            throw new DuplicateException("그사이 소견서가 바뀌었습니다. 다시 열어 확인해 주세요.");
        }
        opinion.change(request);
        opinionRepository.saveAndFlush(opinion);
        audit(userId, "OPINION_CHANGE", opinion);
        return MedicalOpinionResponse.from(opinion);
    }

    private TreatmentEntity lockOwnTreatment(Long userId, Long treatmentId) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        TreatmentStatus status = treatmentService.lockStatus(treatmentId);
        membershipQuery.lockMembership(userId, institution);
        membershipQuery.requireMember(userId);
        if (membershipQuery.lockActiveRole(userId).orElse(null) != RoleType.DOCTOR) {
            throw new ForbiddenException("소견서는 이 병원에서 근무하는 의사만 쓸 수 있습니다.");
        }
        TreatmentEntity treatment = treatmentService.getTreatmentById(treatmentId);
        if (!treatment.getTreatmentDoc().getId().equals(userId)) {
            throw new ForbiddenException("소견서는 이 진료의 담당 의사만 쓸 수 있습니다.");
        }
        if (status == TreatmentStatus.CANCELLED) {
            throw new BusinessException("취소된 진료에는 소견서를 쓸 수 없습니다.");
        }
        return treatment;
    }

    private void audit(Long userId, String action, MedicalOpinionEntity opinion) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(opinion.getOpinionId()), null,
                "treatment=" + opinion.getTreatmentId() + " revision=" + opinion.getRevisionNo(), null, null);
    }

    public static NotFoundException notFound() {
        return new NotFoundException("소견서를 찾을 수 없습니다.");
    }
}
