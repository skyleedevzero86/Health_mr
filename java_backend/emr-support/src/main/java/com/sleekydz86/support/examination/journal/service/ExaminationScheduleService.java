package com.sleekydz86.support.examination.journal.service;

import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationScheduleEntity;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleUpdateRequest;
import com.sleekydz86.support.examination.journal.repository.ExaminationScheduleRepository;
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
public class ExaminationScheduleService {

    private final ExaminationScheduleRepository scheduleRepository;
    private final ExaminationRepository examinationRepository;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final UserMembershipQuery members;
    private final AuditService auditService;

    @Transactional
    public ExaminationScheduleResponse registerSchedule(ExaminationScheduleRegisterRequest request) {

        ExaminationEntity examination = TenantGuard.requireOwned(examinationRepository.findByExaminationId(request.getExaminationId()).orElse(null), "검사 정보를 찾을 수 없습니다.");

        PatientEntity patient = TenantGuard.requireOwned(patientRepository.findByPatientNo(request.getPatientNo()).orElse(null), "환자 정보를 찾을 수 없습니다.");

        TreatmentEntity treatment = TenantGuard.requireOwned(treatmentRepository.findById(request.getTreatmentId()).orElse(null), "진료 정보를 찾을 수 없습니다.");
        ExaminationPatientGuard.requireSamePatient(treatmentRepository, treatment, patient);

        UserEntity user = members.requireActor(request.getUserId());

        ExaminationScheduleEntity schedule = ExaminationScheduleEntity.builder()
                .examinationEntity(examination)
                .patientEntity(patient)
                .treatmentEntity(treatment)
                .userEntity(user)
                .examinationDate(request.getExaminationDate())
                .build();

        ExaminationScheduleEntity saved = scheduleRepository.save(schedule);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationScheduleResponse readSchedule(Long userId, Long scheduleId, String reason) {
        ExaminationScheduleResponse response = getSchedule(scheduleId);
        auditService.logRead(userId, "ExaminationSchedule", String.valueOf(scheduleId), reason);
        return response;
    }

    @Transactional
    public List<ExaminationScheduleResponse> readSchedulesByPatient(Long userId, Long patientNo, String reason) {
        List<ExaminationScheduleResponse> responses = getSchedulesByPatient(patientNo);
        auditService.logRead(userId, "ExaminationSchedule", "patient:" + patientNo, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationScheduleResponse> readSchedulesByExamination(Long userId, Long examinationId, String reason) {
        List<ExaminationScheduleResponse> responses = getSchedulesByExamination(examinationId);
        auditService.logRead(userId, "ExaminationSchedule", "examination:" + examinationId, reason);
        return responses;
    }

    @Transactional
    public List<ExaminationScheduleResponse> readSchedulesByDate(Long userId, LocalDate date, String reason) {
        List<ExaminationScheduleResponse> responses = getSchedulesByDate(date);
        auditService.logRead(userId, "ExaminationSchedule", "date:" + date, reason);
        return responses;
    }

    @Transactional(readOnly = true)
    public ExaminationScheduleResponse getSchedule(Long scheduleId) {
        ExaminationScheduleEntity schedule = TenantGuard.requireOwned(scheduleRepository.findById(scheduleId).orElse(null), "검사 일정을 찾을 수 없습니다.");
        return toResponse(schedule);
    }

    @Transactional(readOnly = true)
    public List<ExaminationScheduleResponse> getSchedulesByPatient(Long patientNo) {
        List<ExaminationScheduleEntity> schedules = scheduleRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return schedules.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationScheduleResponse> getSchedulesByExamination(Long examinationId) {
        List<ExaminationScheduleEntity> schedules = scheduleRepository.findByExaminationEntity_ExaminationIdAndInttCd(examinationId, TenantContext.requireTenantId());
        return schedules.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExaminationScheduleResponse> getSchedulesByDate(LocalDate date) {
        List<ExaminationScheduleEntity> schedules = scheduleRepository.findByExaminationDateAndInttCd(date, TenantContext.requireTenantId());
        return schedules.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public ExaminationScheduleResponse updateSchedule(Long scheduleId, ExaminationScheduleUpdateRequest request) {
        ExaminationScheduleEntity schedule = TenantGuard.requireOwned(scheduleRepository.findById(scheduleId).orElse(null), "검사 일정을 찾을 수 없습니다.");

        ExaminationScheduleEntity updated = ExaminationScheduleEntity.builder()
                .examinationScheduleId(schedule.getExaminationScheduleId())
                .examinationEntity(schedule.getExaminationEntity())
                .patientEntity(schedule.getPatientEntity())
                .treatmentEntity(schedule.getTreatmentEntity())
                .userEntity(schedule.getUserEntity())
                .examinationDate(request.getExaminationDate() != null ? request.getExaminationDate() : schedule.getExaminationDate())
                .build();
        updated.setInttCd(schedule.getInttCd());
        updated.setCreatedDate(schedule.getCreatedDate());

        ExaminationScheduleEntity saved = scheduleRepository.save(updated);
        return toResponse(saved);
    }

    @Transactional
    public ExaminationScheduleResponse deleteSchedule(Long actorId, Long scheduleId, String reason) {
        String cancelReason = CancelReason.require(reason);
        ExaminationScheduleEntity schedule = TenantGuard.requireOwned(scheduleRepository.findById(scheduleId).orElse(null), "검사 일정을 찾을 수 없습니다.");

        ExaminationScheduleResponse response = toResponse(schedule);
        scheduleRepository.delete(schedule);
        auditService.logAuditRequired(actorId, "DELETE", "ExaminationSchedule", String.valueOf(scheduleId), "예정", "취소 사유 " + cancelReason, null, null);
        return response;
    }

    private ExaminationScheduleResponse toResponse(ExaminationScheduleEntity schedule) {
        ExaminationEntity examination = schedule.getExaminationEntity();
        PatientEntity patient = schedule.getPatientEntity();
        TreatmentEntity treatment = schedule.getTreatmentEntity();
        UserEntity user = schedule.getUserEntity();

        return ExaminationScheduleResponse.builder()
                .examinationScheduleId(schedule.getExaminationScheduleId())
                .examinationId(examination.getExaminationId())
                .examinationName(examination.getExaminationName())
                .patientNo(patient.getPatientNo().getValue())
                .patientName(patient.getPatientName())
                .treatmentId(treatment.getTreatmentId())
                .userId(user.getId())
                .userName(user.getName())
                .examinationDate(schedule.getExaminationDate())
                .build();
    }
}

