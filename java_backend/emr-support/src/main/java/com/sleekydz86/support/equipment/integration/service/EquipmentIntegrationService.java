package com.sleekydz86.support.equipment.integration.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import java.nio.charset.StandardCharsets;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.integration.dto.EquipmentIntegrationRequest;
import com.sleekydz86.support.equipment.integration.dto.EquipmentIntegrationResponse;
import com.sleekydz86.support.equipment.integration.entity.EquipmentIntegrationEntity;
import com.sleekydz86.support.equipment.integration.repository.EquipmentIntegrationRepository;
import com.sleekydz86.support.equipment.integration.type.IntegrationProtocol;
import com.sleekydz86.support.equipment.integration.type.IntegrationStatus;
import com.sleekydz86.support.equipment.integration.type.IntegrationType;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EquipmentIntegrationService {

    private final EquipmentIntegrationRepository integrationRepository;
    private final EquipmentRepository equipmentRepository;

    private static final int MAX_SECRET_BYTES = 341;

    static boolean isTooLong(String secret) {
        return secret != null && secret.getBytes(StandardCharsets.UTF_8).length > MAX_SECRET_BYTES;
    }

    @Transactional
    public EquipmentIntegrationResponse registerIntegration(EquipmentIntegrationRequest request) {
        if (isTooLong(request.getApiKey()) || isTooLong(request.getApiSecret())) {
            throw new BusinessException("연동 키와 비밀값은 영문과 숫자로 " + MAX_SECRET_BYTES + "자까지 넣을 수 있습니다.");
        }

        EquipmentEntity equipment = TenantGuard.requireOwned(equipmentRepository.findByEquipmentId(request.getEquipmentId()).orElse(null), "장비 정보를 찾을 수 없습니다.");

        integrationRepository.findByEquipmentEntity_EquipmentId(request.getEquipmentId())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("이미 연동 정보가 등록되어 있습니다.");
                });

        EquipmentIntegrationEntity integration = EquipmentIntegrationEntity.builder()
                .equipmentEntity(equipment)
                .integrationType(request.getIntegrationType())
                .integrationProtocol(request.getIntegrationProtocol())
                .hisEndpointUrl(request.getHisEndpointUrl())
                .hl7EndpointUrl(request.getHl7EndpointUrl())
                .fhirEndpointUrl(request.getFhirEndpointUrl())
                .apiKey(request.getApiKey())
                .apiSecret(request.getApiSecret())
                .integrationStatus(IntegrationStatus.ACTIVE)
                .integrationConfig(request.getIntegrationConfig())
                .build();

        EquipmentIntegrationEntity saved = integrationRepository.save(integration);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public EquipmentIntegrationResponse getIntegration(Long integrationId) {
        EquipmentIntegrationEntity integration = TenantGuard.requireOwned(integrationRepository.findById(integrationId).orElse(null), "연동 정보를 찾을 수 없습니다.");
        return toResponse(integration);
    }

    @Transactional(readOnly = true)
    public EquipmentIntegrationResponse getIntegrationByEquipmentId(Long equipmentId) {
        EquipmentIntegrationEntity integration = TenantGuard.requireOwned(integrationRepository.findByEquipmentEntity_EquipmentId(equipmentId).orElse(null), "해당 장비의 연동 정보를 찾을 수 없습니다.");
        return toResponse(integration);
    }

    @Transactional(readOnly = true)
    public List<EquipmentIntegrationResponse> getIntegrationsByType(IntegrationType type) {
        List<EquipmentIntegrationEntity> integrations = integrationRepository.findByIntegrationTypeAndInttCd(type, TenantContext.requireTenantId());
        return integrations.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<EquipmentIntegrationResponse> getIntegrationsByProtocol(IntegrationProtocol protocol) {
        List<EquipmentIntegrationEntity> integrations = integrationRepository.findByIntegrationProtocolAndInttCd(protocol, TenantContext.requireTenantId());
        return integrations.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public EquipmentIntegrationResponse updateIntegrationStatus(Long integrationId, IntegrationStatus status) {
        EquipmentIntegrationEntity integration = TenantGuard.requireOwned(integrationRepository.findById(integrationId).orElse(null), "연동 정보를 찾을 수 없습니다.");

        integration.changeStatus(status, LocalDateTime.now());
        return toResponse(integration);
    }

    @Transactional
    public void updateLastSyncTime(Long integrationId) {
        EquipmentIntegrationEntity integration = TenantGuard.requireOwned(integrationRepository.findById(integrationId).orElse(null), "연동 정보를 찾을 수 없습니다.");

        integration.changeStatus(integration.getIntegrationStatus(), LocalDateTime.now());
    }

    private EquipmentIntegrationResponse toResponse(EquipmentIntegrationEntity integration) {
        EquipmentEntity equipment = integration.getEquipmentEntity();
        return EquipmentIntegrationResponse.builder()
                .integrationId(integration.getIntegrationId())
                .equipmentId(equipment.getEquipmentId())
                .equipmentName(equipment.getEquipmentName())
                .integrationType(integration.getIntegrationType())
                .integrationProtocol(integration.getIntegrationProtocol())
                .hisEndpointUrl(integration.getHisEndpointUrl())
                .hl7EndpointUrl(integration.getHl7EndpointUrl())
                .fhirEndpointUrl(integration.getFhirEndpointUrl())
                .integrationStatus(integration.getIntegrationStatus())
                .lastSyncTime(integration.getLastSyncTime())
                .createdAt(integration.getCreatedDate())
                .updatedAt(integration.getLastModifiedDate())
                .build();
    }
}