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
import com.sleekydz86.support.examination.entity.BloodBankEntity;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.journal.dto.BloodBankRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.BloodBankResponse;
import com.sleekydz86.support.examination.journal.dto.BloodBankUpdateRequest;
import com.sleekydz86.support.examination.journal.repository.BloodBankRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.springframework.transaction.annotation.Transactional;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.audit.service.ChangedFields;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BloodBankService {

    private final BloodBankRepository bloodBankRepository;
    private final ExaminationRepository examinationRepository;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final UserMembershipQuery members;
    private final AuditService auditService;

    @Transactional
    public BloodBankResponse registerBloodBank(Long actorId, BloodBankRegisterRequest request) {
        BloodBankResponse registered = registerBloodBank(request);
        recordChange(actorId, "CREATE", registered.getBloodBankId(), null);
        return registered;
    }

    @Transactional
    public BloodBankResponse registerBloodBank(BloodBankRegisterRequest request) {
        MedicalActGuard.requireClinician();

        ExaminationEntity examination = TenantGuard.requireOwned(examinationRepository.findByExaminationId(request.getExaminationId()).orElse(null), "검사 정보를 찾을 수 없습니다.");


        PatientEntity patient = TenantGuard.requireOwned(patientRepository.findByPatientNo(request.getPatientNo()).orElse(null), "환자 정보를 찾을 수 없습니다.");

        TreatmentEntity treatment = TenantGuard.requireOwned(treatmentRepository.findById(request.getTreatmentId()).orElse(null), "진료 정보를 찾을 수 없습니다.");
        ExaminationPatientGuard.requireSamePatient(treatmentRepository, treatment, patient);

        UserEntity user = members.requireActor(request.getUserId());

        BloodBankEntity bloodBank = BloodBankEntity.builder()
                .examinationEntity(examination)
                .patientEntity(patient)
                .treatmentEntity(treatment)
                .userEntity(user)
                .examinationTime(request.getExaminationTime())
                .bloodType(request.getBloodType())
                .build();

        BloodBankEntity saved = bloodBankRepository.save(bloodBank);
        return toResponse(saved);
    }

    @Transactional
    public BloodBankResponse readBloodBank(Long userId, Long bloodBankId, String reason) {
        BloodBankResponse response = getBloodBank(bloodBankId);
        auditService.logRead(userId, "BloodBank", String.valueOf(bloodBankId), reason);
        return response;
    }

    @Transactional
    public List<BloodBankResponse> readBloodBanksByPatient(Long userId, Long patientNo, String reason) {
        List<BloodBankResponse> responses = getBloodBanksByPatient(patientNo);
        auditService.logRead(userId, "BloodBank", "patient:" + patientNo, reason);
        return responses;
    }

    @Transactional
    public List<BloodBankResponse> readBloodBanksByBloodType(Long userId, String bloodType, String reason) {
        List<BloodBankResponse> responses = getBloodBanksByBloodType(bloodType);
        auditService.logRead(userId, "BloodBank", "blood-type:" + bloodType, reason);
        return responses;
    }

    @Transactional(readOnly = true)
    public BloodBankResponse getBloodBank(Long bloodBankId) {
        BloodBankEntity bloodBank = TenantGuard.requireOwned(bloodBankRepository.findById(bloodBankId).orElse(null), "혈액은행 정보를 찾을 수 없습니다.");
        return toResponse(bloodBank);
    }

    @Transactional(readOnly = true)
    public List<BloodBankResponse> getBloodBanksByPatient(Long patientNo) {
        List<BloodBankEntity> bloodBanks = bloodBankRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return bloodBanks.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<BloodBankResponse> getBloodBanksByBloodType(String bloodType) {
        List<BloodBankEntity> bloodBanks = bloodBankRepository.findByBloodTypeAndInttCd(bloodType, TenantContext.requireTenantId());
        return bloodBanks.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public BloodBankResponse updateBloodBank(Long actorId, Long bloodBankId, BloodBankUpdateRequest request) {
        MedicalActGuard.requireClinician();
        Map<String, Object> before = fields(TenantGuard.requireOwned(bloodBankRepository.lockById(bloodBankId).orElse(null), "혈액은행 정보를 찾을 수 없습니다."));
        BloodBankResponse updated = updateBloodBank(bloodBankId, request);
        recordChange(actorId, "UPDATE", bloodBankId, ChangedFields.between(before,
                fields(bloodBankRepository.findById(bloodBankId).orElseThrow())));
        return updated;
    }

    private void recordChange(Long actorId, String action, Long bloodBankId, Object detail) {
        auditService.logAuditRequired(actorId, action, "BloodBank", String.valueOf(bloodBankId), null, detail, null, null);
    }

    private static Map<String, Object> fields(BloodBankEntity bloodBank) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("검사 시각", bloodBank.getExaminationTime());
        fields.put("혈액형", bloodBank.getBloodType());
        return fields;
    }

    @Transactional
    public BloodBankResponse updateBloodBank(Long bloodBankId, BloodBankUpdateRequest request) {
        MedicalActGuard.requireClinician();
        BloodBankEntity bloodBank = TenantGuard.requireOwned(bloodBankRepository.lockById(bloodBankId).orElse(null), "혈액은행 정보를 찾을 수 없습니다.");

        BloodBankEntity updated = BloodBankEntity.builder()
                .bloodBankId(bloodBank.getBloodBankId())
                .examinationEntity(bloodBank.getExaminationEntity())
                .patientEntity(bloodBank.getPatientEntity())
                .treatmentEntity(bloodBank.getTreatmentEntity())
                .userEntity(bloodBank.getUserEntity())
                .examinationTime(request.getExaminationTime() != null ? request.getExaminationTime() : bloodBank.getExaminationTime())
                .bloodType(request.getBloodType() != null ? request.getBloodType() : bloodBank.getBloodType())
                .build();
        updated.setInttCd(bloodBank.getInttCd());
        updated.setCreatedDate(bloodBank.getCreatedDate());

        BloodBankEntity saved = bloodBankRepository.save(updated);
        return toResponse(saved);
    }

    @Transactional
    public BloodBankResponse deleteBloodBank(Long actorId, Long bloodBankId, String reason) {
        String cancelReason = CancelReason.require(reason);
        BloodBankEntity bloodBank = TenantGuard.requireOwned(bloodBankRepository.lockById(bloodBankId).orElse(null), "혈액은행 정보를 찾을 수 없습니다.");

        BloodBankResponse response = toResponse(bloodBank);
        if (bloodBankRepository.cancelIfActive(bloodBankId, actorId, java.time.LocalDateTime.now(), cancelReason) != 1) {
            throw new NotFoundException("이미 취소한 기록입니다.");
        }
        auditService.logAuditRequired(actorId, "DELETE", "BloodBank", String.valueOf(bloodBankId), "사용 중", "취소 사유 " + cancelReason, null, null);
        return response;
    }

    private BloodBankResponse toResponse(BloodBankEntity bloodBank) {
        ExaminationEntity examination = bloodBank.getExaminationEntity();
        PatientEntity patient = bloodBank.getPatientEntity();
        TreatmentEntity treatment = bloodBank.getTreatmentEntity();
        UserEntity user = bloodBank.getUserEntity();

        return BloodBankResponse.builder()
                .bloodBankId(bloodBank.getBloodBankId())
                .examinationId(examination.getExaminationId())
                .examinationName(examination.getExaminationName())
                .patientNo(patient.getPatientNo().getValue())
                .patientName(patient.getPatientName())
                .treatmentId(treatment.getTreatmentId())
                .userId(user.getId())
                .userName(user.getName())
                .examinationTime(bloodBank.getExaminationTime())
                .bloodType(bloodBank.getBloodType())
                .build();
    }
}

