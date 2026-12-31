package com.sleekydz86.support.examination.journal.service;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.beans.factory.annotation.Autowired;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultUpdateRequest;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.springframework.transaction.annotation.Transactional;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.audit.service.ChangedFields;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExaminationResultService {

    private final ExaminationResultRepository resultRepository;
    private final ExaminationRepository examinationRepository;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final AuditService auditService;
    private final UserMembershipQuery membershipQuery;

    @Autowired(required = false)
    private List<ExaminationConfirmListener> confirmListeners = List.of();

    @Transactional
    public ExaminationResultResponse registerResult(Long actorId, ExaminationResultRegisterRequest request) {
        ExaminationResultResponse registered = registerResult(request);
        recordChange(actorId, "CREATE", registered.getExaminationResultId(), null);
        return registered;
    }

    @Transactional
    public ExaminationResultResponse registerResult(ExaminationResultRegisterRequest request) {
        MedicalActGuard.requireClinician();

        ExaminationEntity examination = TenantGuard.requireOwned(examinationRepository.findByExaminationId(request.getExaminationId()).orElse(null), "검사 정보를 찾을 수 없습니다.");

        PatientEntity patient = TenantGuard.requireOwned(patientRepository.findByPatientNo(request.getPatientNo()).orElse(null), "환자 정보를 찾을 수 없습니다.");

        TreatmentEntity treatment = TenantGuard.requireOwned(treatmentRepository.findById(request.getTreatmentId()).orElse(null), "진료 정보를 찾을 수 없습니다.");
        ExaminationPatientGuard.requireSamePatient(treatmentRepository, treatment, patient);

        ExaminationResultEntity result = ExaminationResultEntity.builder()
                .examinationEntity(examination)
                .patientEntity(patient)
                .treatmentEntity(treatment)
                .examinationDate(request.getExaminationDate())
                .examinationResult(request.getExaminationResult())
                .examinationNormal(request.getExaminationNormal())
                .examinationNotes(request.getExaminationNotes())
                .build();

        ExaminationResultEntity saved = resultRepository.save(result);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationResultResponse readResult(Long userId, Long resultId, String reason) {
        ExaminationResultResponse response = getResult(resultId);
        auditService.logRead(userId, "ExaminationResult", String.valueOf(resultId), reason);
        return response;
    }

    @Transactional
    public List<ExaminationResultResponse> readResultsByPatient(Long userId, Long patientNo, String reason) {
        List<ExaminationResultResponse> responses = getResultsByPatient(patientNo);
        auditService.logRead(userId, "ExaminationResult", "patient:" + patientNo, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationResultResponse> readResultsByExamination(Long userId, Long examinationId, String reason) {
        List<ExaminationResultResponse> responses = getResultsByExamination(examinationId);
        auditService.logRead(userId, "ExaminationResult", "examination:" + examinationId, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationResultResponse> readResultsByDate(Long userId, LocalDate date, String reason) {
        List<ExaminationResultResponse> responses = getResultsByDate(date);
        auditService.logRead(userId, "ExaminationResult", "date:" + date, reason);
        return responses;
    }

    @Transactional(readOnly = true)
    public ExaminationResultResponse getResult(Long resultId) {
        ExaminationResultEntity result = TenantGuard.requireOwned(resultRepository.findById(resultId).orElse(null), "검사 결과를 찾을 수 없습니다.");
        return toResponse(result);
    }

    @Transactional(readOnly = true)
    public List<ExaminationResultResponse> getResultsByPatient(Long patientNo) {
        List<ExaminationResultEntity> results = resultRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return results.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationResultResponse> getResultsByExamination(Long examinationId) {
        List<ExaminationResultEntity> results = resultRepository.findByExaminationEntity_ExaminationIdAndInttCd(examinationId, TenantContext.requireTenantId());
        return results.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationResultResponse> getResultsByDate(LocalDate date) {
        List<ExaminationResultEntity> results = resultRepository.findByExaminationDateAndInttCd(date, TenantContext.requireTenantId());
        return results.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public ExaminationResultResponse updateResult(Long actorId, Long resultId, ExaminationResultUpdateRequest request) {
        MedicalActGuard.requireClinician();
        Map<String, Object> before = fields(TenantGuard.requireOwned(resultRepository.lockById(resultId).orElse(null), "검사 결과를 찾을 수 없습니다."));
        ExaminationResultResponse updated = updateResult(resultId, request);
        recordChange(actorId, "UPDATE", resultId, ChangedFields.between(before,
                fields(resultRepository.findById(resultId).orElseThrow())));
        return updated;
    }

    private void recordChange(Long actorId, String action, Long resultId, Object detail) {
        auditService.logAuditRequired(actorId, action, "ExaminationResult", String.valueOf(resultId), null, detail, null, null);
    }

    private static Map<String, Object> fields(ExaminationResultEntity result) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("검사일", result.getExaminationDate());
        fields.put("결과", result.getExaminationResult());
        fields.put("정상 여부", result.getExaminationNormal());
        fields.put("비고", result.getExaminationNotes());
        return fields;
    }

    @Transactional
    public ExaminationResultResponse updateResult(Long resultId, ExaminationResultUpdateRequest request) {
        MedicalActGuard.requireClinician();
        ExaminationResultEntity result = TenantGuard.requireOwned(resultRepository.lockById(resultId).orElse(null), "검사 결과를 찾을 수 없습니다.");

        requireNotConfirmed(result);
        ExaminationResultEntity updated = ExaminationResultEntity.builder()
                .examinationResultId(result.getExaminationResultId())
                .examinationEntity(result.getExaminationEntity())
                .patientEntity(result.getPatientEntity())
                .treatmentEntity(result.getTreatmentEntity())
                .examinationDate(request.getExaminationDate() != null ? request.getExaminationDate() : result.getExaminationDate())
                .examinationResult(request.getExaminationResult() != null ? request.getExaminationResult() : result.getExaminationResult())
                .examinationNormal(request.getExaminationNormal() != null ? request.getExaminationNormal() : result.getExaminationNormal())
                .examinationNotes(request.getExaminationNotes() != null ? request.getExaminationNotes() : result.getExaminationNotes())
                .build();
        updated.setInttCd(result.getInttCd());
        updated.setCreatedDate(result.getCreatedDate());

        ExaminationResultEntity saved = resultRepository.save(updated);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationResultResponse deleteResult(Long actorId, Long resultId, String reason) {
        String cancelReason = CancelReason.require(reason);
        ExaminationResultEntity result = TenantGuard.requireOwned(resultRepository.lockById(resultId).orElse(null), "검사 결과를 찾을 수 없습니다.");

        requireNotConfirmed(result);
        ExaminationResultResponse response = toResponse(result);
        if (resultRepository.cancelIfActive(resultId, actorId, java.time.LocalDateTime.now(), cancelReason) != 1) {
            throw new NotFoundException("이미 취소한 기록입니다.");
        }
        auditService.logAuditRequired(actorId, "DELETE", "ExaminationResult", String.valueOf(resultId), "사용 중", "취소 사유 " + cancelReason, null, null);
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ExaminationResultResponse confirm(Long doctorId, Long resultId) {
        ExaminationResultEntity result = lockForConfirm(doctorId, resultId);
        requireNotConfirmed(result);
        if (result.getExaminationResult() == null || result.getExaminationResult().isBlank() || result.getExaminationDate() == null) {
            throw new BusinessException("검사일과 결과가 있어야 확정할 수 있습니다.");
        }
        result.confirm(doctorId);
        resultRepository.saveAndFlush(result);
        auditService.logAuditRequired(doctorId, "EXAM_CONFIRM", "ExaminationResult", String.valueOf(resultId), "확정 전", "확정", null, null);
        return toResponse(result);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ExaminationResultResponse unconfirm(Long doctorId, Long resultId, String reason) {
        String cancelReason = CancelReason.require(reason);
        ExaminationResultEntity result = lockForConfirm(doctorId, resultId);
        if (!result.isConfirmed()) {
            throw new BusinessException("확정하지 않은 검사 결과입니다.");
        }
        result.unconfirm();
        resultRepository.saveAndFlush(result);
        auditService.logAuditRequired(doctorId, "EXAM_UNCONFIRM", "ExaminationResult", String.valueOf(resultId), "확정",
                "확정 해제 사유 " + cancelReason, null, null);
        confirmListeners.forEach(listener -> listener.unconfirmed(doctorId, result.getTreatmentEntity().getTreatmentId(), cancelReason));
        return toResponse(result);
    }

    private ExaminationResultEntity lockForConfirm(Long doctorId, Long resultId) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        Long treatmentId = resultRepository.findTreatmentId(resultId, institution).orElseThrow(ExaminationResultService::notFound);
        String status = treatmentRepository.lockStatus(treatmentId, institution).orElseThrow(ExaminationResultService::notFound);
        if ("CANCELLED".equals(status)) {
            throw new BusinessException("취소된 진료의 검사 결과는 확정하거나 풀 수 없습니다.");
        }
        ExaminationResultEntity result = resultRepository.lockById(resultId).orElseThrow(ExaminationResultService::notFound);
        membershipQuery.lockMembership(doctorId, institution);
        if (membershipQuery.lockActiveRole(doctorId).orElse(null) != RoleType.DOCTOR) {
            throw new ForbiddenException("검사 결과는 이 병원에서 근무하는 의사만 확정하거나 풀 수 있습니다.");
        }
        membershipQuery.requireMember(doctorId);
        return result;
    }

    private static void requireNotConfirmed(ExaminationResultEntity result) {
        if (result.isConfirmed()) {
            throw new BusinessException("확정한 검사 결과입니다. 고치거나 지우려면 먼저 확정을 풀어 주세요.");
        }
    }

    private static NotFoundException notFound() {
        return new NotFoundException("검사 결과를 찾을 수 없습니다.");
    }

    private ExaminationResultResponse toResponse(ExaminationResultEntity result) {
        ExaminationEntity examination = result.getExaminationEntity();
        PatientEntity patient = result.getPatientEntity();
        TreatmentEntity treatment = result.getTreatmentEntity();

        return ExaminationResultResponse.builder()
                .examinationResultId(result.getExaminationResultId())
                .examinationId(examination.getExaminationId())
                .examinationName(examination.getExaminationName())
                .patientNo(patient.getPatientNo().getValue())
                .patientName(patient.getPatientName())
                .treatmentId(treatment.getTreatmentId())
                .examinationDate(result.getExaminationDate())
                .examinationResult(result.getExaminationResult())
                .examinationNormal(result.getExaminationNormal())
                .examinationNotes(result.getExaminationNotes())
                .resultUnit(result.getResultUnit())
                .referenceRange(result.getReferenceRange())
                .confirmedAt(result.getConfirmedAt())
                .confirmedBy(result.getConfirmedBy())
                .build();
    }
}

