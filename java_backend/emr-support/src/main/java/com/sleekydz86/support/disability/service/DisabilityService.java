package com.sleekydz86.support.disability.service;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.support.disability.dto.CareInstitutionRecommendationResponse;
import com.sleekydz86.support.disability.dto.DisabilityRegisterRequest;
import com.sleekydz86.support.disability.dto.DisabilityResponse;
import com.sleekydz86.support.disability.dto.DisabilityUpdateRequest;
import com.sleekydz86.support.disability.dto.DisabilityWithCareInstitutionResponse;
import com.sleekydz86.support.disability.entity.DisabilityEntity;
import com.sleekydz86.support.disability.repository.DisabilityRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DisabilityService {

    private final DisabilityRepository disabilityRepository;
    private final PatientRepository patientRepository;
    private final PatientService patientService;
    private final DisabilityCareInstitutionService careInstitutionService;
    private final AuditService auditService;
    private final InstitutionService institutionService;

    @Transactional
    public DisabilityEntity registerDisability(DisabilityRegisterRequest request) {

        PatientEntity patient = requirePatientInCurrentInstitution(request.getPatientNo());

      DisabilityEntity existingDisability = disabilityRepository.findByPatientEntity(patient);
        if (existingDisability != null) {
            throw new DuplicateException("이미 해당 환자에 대한 장애인 정보가 등록되어 있습니다.");
        }

        Boolean needsAssistiveDevice = "Y".equalsIgnoreCase(request.getDisabilityDeviceYN()) || 
                                        "true".equalsIgnoreCase(request.getDisabilityDeviceYN());
        
        DisabilityEntity disabilityEntity = DisabilityEntity.builder()
                .patientEntity(patient)
                .disabilityGrade(request.getDisabilityGrade())
                .disabilityType(request.getDisabilityType())
                .needsAssistiveDevice(needsAssistiveDevice)
                .disabilityDeviceType(request.getDisabilityDeviceType())
                .build();

        return disabilityRepository.save(disabilityEntity);
    }

    private PatientEntity requirePatientInCurrentInstitution(Long patientNo) {
        return patientRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
    }

    public DisabilityResponse toResponse(DisabilityEntity entity) {
        return toResponse(entity, institutionService.findNameByCode(entity.getPatientEntity().getInttCd()));
    }

    private DisabilityResponse toResponse(DisabilityEntity entity, String institutionName) {
        PatientEntity patient = entity.getPatientEntity();
        return new DisabilityResponse(
                entity.getDisabilityId(),
                patient.getPatientNo().getValue(),
                patient.getPatientName(),
                entity.getDisabilityGrade(),
                entity.getDisabilityType(),
                entity.getDisabilityDeviceYNValue(),
                entity.getDisabilityDeviceType(),
                patient.getInttCd(),
                institutionName);
    }

    @Transactional
    public DisabilityResponse readDisability(Long userId, Long patientNo, String reason) {
        DisabilityResponse response = readDisabilityByPatientNo(patientNo);
        auditService.logRead(userId, "Disability", "patient:" + patientNo, reason);
        return response;
    }

    @Transactional
    public List<DisabilityResponse> readDisabilities(Long userId, String reason) {
        List<DisabilityResponse> responses = readAllDisabilities();
        auditService.logRead(userId, "Disability", "all", reason);
        return responses;
    }

    @Transactional
    public DisabilityWithCareInstitutionResponse readDisabilityWithRecommendations(Long userId, Long patientNo, String reason) {
        DisabilityWithCareInstitutionResponse response = getDisabilityWithRecommendations(patientNo);
        auditService.logRead(userId, "Disability", "recommendations:patient:" + patientNo, reason);
        return response;
    }

    public DisabilityResponse readDisabilityByPatientNo(Long patientNo) {
        requirePatientInCurrentInstitution(patientNo);
        Optional<DisabilityEntity> disabilityEntityOptional =
                disabilityRepository.findByPatientEntity_PatientNo(patientNo);

        if (disabilityEntityOptional.isPresent()) {
            DisabilityEntity disabilityEntity = disabilityEntityOptional.get();
            PatientEntity patient = disabilityEntity.getPatientEntity();

            return toResponse(disabilityEntity);
        }
        throw new NotFoundException("장애인 정보를 찾을 수 없습니다.");
    }

    public List<DisabilityResponse> readAllDisabilities() {
        String institutionCode = TenantContext.requireTenantId();
        String institutionName = institutionService.findNameByCode(institutionCode);
        List<DisabilityEntity> disabilityEntities =
                disabilityRepository.findAllByPatientInstitution(institutionCode);

        return disabilityEntities.stream()
                .map(disabilityEntity -> toResponse(disabilityEntity, institutionName))
                .toList();
    }

    @Transactional
    public DisabilityEntity updateDisability(Long patientNo, DisabilityUpdateRequest request) {
        PatientEntity patientEntity = requirePatientInCurrentInstitution(patientNo);

        DisabilityEntity disabilityEntity = disabilityRepository.findByPatientEntity(patientEntity);
        if (disabilityEntity == null) {
            throw new NotFoundException("장애인 정보를 찾을 수 없습니다.");
        }

        Boolean needsAssistiveDevice;
        if (request.getDisabilityDeviceYN() != null && !request.getDisabilityDeviceYN().isBlank()) {
            needsAssistiveDevice = "Y".equalsIgnoreCase(request.getDisabilityDeviceYN()) || 
                                   "true".equalsIgnoreCase(request.getDisabilityDeviceYN());
        } else {
            needsAssistiveDevice = disabilityEntity.getNeedsAssistiveDevice();
        }
        
        DisabilityEntity updatedEntity = DisabilityEntity.builder()
                .disabilityId(disabilityEntity.getDisabilityId())
                .patientEntity(patientEntity)
                .disabilityGrade(request.getDisabilityGrade() != null && !request.getDisabilityGrade().isBlank()
                        ? request.getDisabilityGrade()
                        : disabilityEntity.getDisabilityGrade())
                .disabilityType(request.getDisabilityType() != null && !request.getDisabilityType().isBlank()
                        ? request.getDisabilityType()
                        : disabilityEntity.getDisabilityType())
                .needsAssistiveDevice(needsAssistiveDevice)
                .disabilityDeviceType(!Boolean.TRUE.equals(needsAssistiveDevice)
                        ? null
                        : request.getDisabilityDeviceType() != null && !request.getDisabilityDeviceType().isBlank()
                                ? request.getDisabilityDeviceType()
                                : disabilityEntity.getDisabilityDeviceType())
                .build();

        updatedEntity.setCreatedDate(disabilityEntity.getCreatedDate());
        return disabilityRepository.save(updatedEntity);
    }

    @Transactional
    public DisabilityResponse deleteDisability(Long patientNo) {

        PatientEntity patientEntity = requirePatientInCurrentInstitution(patientNo);

        DisabilityEntity disabilityEntity = disabilityRepository.findByPatientEntity(patientEntity);
        if (disabilityEntity == null) {
            throw new NotFoundException("장애인 정보를 찾을 수 없습니다.");
        }

        PatientEntity patient = disabilityEntity.getPatientEntity();
        DisabilityResponse deletedDisability = toResponse(disabilityEntity);

        disabilityRepository.delete(disabilityEntity);

        return deletedDisability;
    }

    public DisabilityWithCareInstitutionResponse getDisabilityWithRecommendations(Long patientNo) {
        DisabilityResponse disabilityInfo = readDisabilityByPatientNo(patientNo);


        List<CareInstitutionRecommendationResponse> recommendations =
            careInstitutionService.recommendInstitutions(patientNo);

        return DisabilityWithCareInstitutionResponse.builder()
            .disabilityInfo(disabilityInfo)
            .recommendedInstitutions(recommendations)
            .build();
    }
}