package com.sleekydz86.support.examination.journal.service;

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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExaminationResultService {

    private final ExaminationResultRepository resultRepository;
    private final ExaminationRepository examinationRepository;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final AuditService auditService;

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
    public ExaminationResultResponse updateResult(Long resultId, ExaminationResultUpdateRequest request) {
        MedicalActGuard.requireClinician();
        ExaminationResultEntity result = TenantGuard.requireOwned(resultRepository.lockById(resultId).orElse(null), "검사 결과를 찾을 수 없습니다.");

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

        ExaminationResultResponse response = toResponse(result);
        if (resultRepository.cancelIfActive(resultId, actorId, java.time.LocalDateTime.now(), cancelReason) != 1) {
            throw new NotFoundException("이미 취소한 기록입니다.");
        }
        auditService.logAuditRequired(actorId, "DELETE", "ExaminationResult", String.valueOf(resultId), "사용 중", "취소 사유 " + cancelReason, null, null);
        return response;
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
                .build();
    }
}

