package com.sleekydz86.support.examination.journal.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationJournalEntity;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalUpdateRequest;
import com.sleekydz86.support.examination.repository.ExaminationJournalRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.springframework.transaction.annotation.Transactional;
import com.sleekydz86.core.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.stream.Collectors;


@Service
@RequiredArgsConstructor
public class ExaminationJournalService {

    private final ExaminationJournalRepository journalRepository;
    private final ExaminationRepository examinationRepository;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final UserMembershipQuery members;
    private final EquipmentRepository equipmentRepository;
    private final AuditService auditService;

    @Transactional
    public ExaminationJournalResponse registerJournal(ExaminationJournalRegisterRequest request) {
        MedicalActGuard.requireClinician();

        ExaminationEntity examination = TenantGuard.requireOwned(examinationRepository.findByExaminationId(request.getExaminationId()).orElse(null), "검사 정보를 찾을 수 없습니다.");


        PatientEntity patient = TenantGuard.requireOwned(patientRepository.findByPatientNo(request.getPatientNo()).orElse(null), "환자 정보를 찾을 수 없습니다.");

        TreatmentEntity treatment = TenantGuard.requireOwned(treatmentRepository.findById(request.getTreatmentId()).orElse(null), "진료 정보를 찾을 수 없습니다.");
        ExaminationPatientGuard.requireSamePatient(treatmentRepository, treatment, patient);

        UserEntity user = members.requireActor(request.getUserId());

        EquipmentEntity equipment = TenantGuard.requireOwned(equipmentRepository.findByEquipmentId(request.getEquipmentId()).orElse(null), "장비 정보를 찾을 수 없습니다.");

        ExaminationJournalEntity journal = ExaminationJournalEntity.builder()
                .examinationEntity(examination)
                .patientEntity(patient)
                .treatmentEntity(treatment)
                .userEntity(user)
                .equipmentEntity(equipment)
                .examinationTime(request.getExaminationTime())
                .examinationEquipmentUsage(request.getExaminationEquipmentUsage())
                .examinationNotes(request.getExaminationNotes())
                .build();

        ExaminationJournalEntity saved = journalRepository.save(journal);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationJournalResponse readJournal(Long userId, Long journalId, String reason) {
        ExaminationJournalResponse response = getJournal(journalId);
        auditService.logRead(userId, "ExaminationJournal", String.valueOf(journalId), reason);
        return response;
    }

    @Transactional
    public List<ExaminationJournalResponse> readJournalsByPatient(Long userId, Long patientNo, String reason) {
        List<ExaminationJournalResponse> responses = getJournalsByPatient(patientNo);
        auditService.logRead(userId, "ExaminationJournal", "patient:" + patientNo, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationJournalResponse> readJournalsByExamination(Long userId, Long examinationId, String reason) {
        List<ExaminationJournalResponse> responses = getJournalsByExamination(examinationId);
        auditService.logRead(userId, "ExaminationJournal", "examination:" + examinationId, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationJournalResponse> readJournalsByTreatment(Long userId, Long treatmentId, String reason) {
        List<ExaminationJournalResponse> responses = getJournalsByTreatment(treatmentId);
        auditService.logRead(userId, "ExaminationJournal", "treatment:" + treatmentId, reason);
        return responses;
    }

    @Transactional(readOnly = true)
    public ExaminationJournalResponse getJournal(Long journalId) {
        ExaminationJournalEntity journal = TenantGuard.requireOwned(journalRepository.findById(journalId).orElse(null), "검사 일지를 찾을 수 없습니다.");
        return toResponse(journal);
    }

    @Transactional(readOnly = true)
    public List<ExaminationJournalResponse> getJournalsByPatient(Long patientNo) {
        List<ExaminationJournalEntity> journals = journalRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return journals.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationJournalResponse> getJournalsByExamination(Long examinationId) {
        List<ExaminationJournalEntity> journals = journalRepository.findByExaminationEntity_ExaminationIdAndInttCd(examinationId, TenantContext.requireTenantId());
        return journals.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationJournalResponse> getJournalsByTreatment(Long treatmentId) {
        List<ExaminationJournalEntity> journals = journalRepository.findByTreatmentEntity_TreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId());
        return journals.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public ExaminationJournalResponse updateJournal(Long journalId, ExaminationJournalUpdateRequest request) {
        MedicalActGuard.requireClinician();
        ExaminationJournalEntity journal = TenantGuard.requireOwned(journalRepository.lockById(journalId).orElse(null), "검사 일지를 찾을 수 없습니다.");

        ExaminationJournalEntity updated = ExaminationJournalEntity.builder()
                .examinationJournalId(journal.getExaminationJournalId())
                .examinationEntity(journal.getExaminationEntity())
                .patientEntity(journal.getPatientEntity())
                .treatmentEntity(journal.getTreatmentEntity())
                .userEntity(journal.getUserEntity())
                .equipmentEntity(journal.getEquipmentEntity())
                .examinationTime(request.getExaminationTime() != null ? request.getExaminationTime() : journal.getExaminationTime())
                .examinationEquipmentUsage(request.getExaminationEquipmentUsage() != null ? request.getExaminationEquipmentUsage() : journal.getExaminationEquipmentUsage())
                .examinationNotes(request.getExaminationNotes() != null ? request.getExaminationNotes() : journal.getExaminationNotes())
                .build();
        updated.setInttCd(journal.getInttCd());
        updated.setCreatedDate(journal.getCreatedDate());

        ExaminationJournalEntity saved = journalRepository.save(updated);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationJournalResponse deleteJournal(Long actorId, Long journalId, String reason) {
        String cancelReason = CancelReason.require(reason);
        ExaminationJournalEntity journal = TenantGuard.requireOwned(journalRepository.lockById(journalId).orElse(null), "검사 일지를 찾을 수 없습니다.");

        ExaminationJournalResponse response = toResponse(journal);
        if (journalRepository.cancelIfActive(journalId, actorId, java.time.LocalDateTime.now(), cancelReason) != 1) {
            throw new NotFoundException("이미 취소한 기록입니다.");
        }
        auditService.logAuditRequired(actorId, "DELETE", "ExaminationJournal", String.valueOf(journalId), "사용 중", "취소 사유 " + cancelReason, null, null);
        return response;
    }

    private ExaminationJournalResponse toResponse(ExaminationJournalEntity journal) {
        ExaminationEntity examination = journal.getExaminationEntity();
        PatientEntity patient = journal.getPatientEntity();
        TreatmentEntity treatment = journal.getTreatmentEntity();
        UserEntity user = journal.getUserEntity();
        EquipmentEntity equipment = journal.getEquipmentEntity();

        return ExaminationJournalResponse.builder()
                .examinationJournalId(journal.getExaminationJournalId())
                .examinationId(examination.getExaminationId())
                .examinationName(examination.getExaminationName())
                .patientNo(patient.getPatientNo().getValue())
                .patientName(patient.getPatientName())
                .treatmentId(treatment.getTreatmentId())
                .userId(user.getId())
                .userName(user.getName())
                .equipmentId(equipment.getEquipmentId())
                .equipmentName(equipment.getEquipmentName())
                .examinationTime(journal.getExaminationTime())
                .examinationEquipmentUsage(journal.getExaminationEquipmentUsage())
                .examinationNotes(journal.getExaminationNotes())
                .build();
    }
}

