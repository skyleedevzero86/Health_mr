package com.sleekydz86.finance.contract.service;

import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.finance.contract.dto.ContractRelayDetailResponse;
import com.sleekydz86.finance.contract.dto.ContractRelayRequest;
import com.sleekydz86.finance.contract.dto.ContractRelayResponse;
import com.sleekydz86.finance.contract.dto.ContractRelayUpdateRequest;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class ContractRelayService implements BaseService<ContractRelayEntity, Long> {

    private final ContractRelayRepository contractRelayRepository;
    private final PatientService patientService;
    private final ContractService contractService;
    private final AuditService auditService;

    public ContractRelayResponse getContractRelayById(Long contractRelayId) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);
        return ContractRelayResponse.from(relay);
    }

    @Transactional
    public ContractRelayDetailResponse readContractRelayDetail(Long userId, Long contractRelayId, String reason) {
        ContractRelayDetailResponse response = getContractRelayDetailById(contractRelayId);
        auditService.logRead(userId, "ContractRelay", String.valueOf(contractRelayId), reason);
        return response;
    }

    @Transactional
    public Page<ContractRelayResponse> readAllContractRelays(Long userId, Pageable pageable, String reason) {
        Page<ContractRelayResponse> relays = getAllContractRelays(pageable);
        auditService.logRead(userId, "ContractRelay", "all", reason);
        return relays;
    }

    @Transactional
    public List<ContractRelayResponse> readContractRelaysByPatientNo(Long userId, Long patientNo, String reason) {
        List<ContractRelayResponse> relays = getContractRelaysByPatientNo(patientNo);
        auditService.logRead(userId, "ContractRelay", "patient:" + patientNo, reason);
        return relays;
    }

    @Transactional
    public List<ContractRelayResponse> readActiveContractRelaysByPatientNo(Long userId, Long patientNo, String reason) {
        List<ContractRelayResponse> relays = getActiveContractRelaysByPatientNo(patientNo);
        auditService.logRead(userId, "ContractRelay", "patient:" + patientNo + ":active", reason);
        return relays;
    }

    @Transactional
    public Page<ContractRelayResponse> readContractRelaysByContractCode(Long userId, Long contractCode, Pageable pageable, String reason) {
        Page<ContractRelayResponse> relays = getContractRelaysByContractCode(contractCode, pageable);
        auditService.logRead(userId, "ContractRelay", "contract:" + contractCode, reason);
        return relays;
    }

    public ContractRelayDetailResponse getContractRelayDetailById(Long contractRelayId) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);
        return ContractRelayDetailResponse.from(relay);
    }

    public Page<ContractRelayResponse> getAllContractRelays(Pageable pageable) {
        Page<ContractRelayEntity> relays = contractRelayRepository.findPageInInstitution(TenantContext.requireTenantId(), StablePage.of(pageable, ContractRelayEntity.class, "contractRelayId"));
        return relays.map(ContractRelayResponse::from);
    }

    public List<ContractRelayResponse> getContractRelaysByPatientNo(Long patientNo) {
        patientService.getPatientInInstitution(patientNo);
        List<ContractRelayEntity> relays = contractRelayRepository.findByPatientEntity_PatientNo(patientNo);
        return relays.stream().map(ContractRelayResponse::from).collect(Collectors.toList());
    }

    public Page<ContractRelayResponse> getContractRelaysByContractCode(Long contractCode, Pageable pageable) {
        contractService.getContractByCode(contractCode);
        List<ContractRelayEntity> relays = contractRelayRepository.findByContractCodeInInstitution(
                contractCode, TenantContext.requireTenantId());
        return new org.springframework.data.domain.PageImpl<>(
                relays.stream().map(ContractRelayResponse::from).collect(Collectors.toList()),
                pageable,
                relays.size());
    }

    public List<ContractRelayResponse> getActiveContractRelaysByPatientNo(Long patientNo) {
        patientService.getPatientInInstitution(patientNo);
        List<ContractRelayEntity> relays = contractRelayRepository.findActiveContractRelaysByPatientNo(patientNo);
        return relays.stream().map(ContractRelayResponse::from).collect(Collectors.toList());
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ContractRelayResponse createContractRelay(ContractRelayRequest request) {

        var patient = patientService.getPatientInInstitution(request.getPatientNo());

        ContractEntity contract = contractService.requireContract(request.getContractCode());

        if (contractRelayRepository.findByPatientEntity_PatientNoAndContractEntity_ContractCode(
                request.getPatientNo(), request.getContractCode()).isPresent()) {
            throw new DuplicateException("이미 연결된 환자-계약처입니다.");
        }

        ContractRelayEntity relay = ContractRelayEntity.builder()
                .patientEntity(patient)
                .contractEntity(contract)
                .isActive(true)
                .build();

        ContractRelayEntity saved = contractRelayRepository.save(relay);
        return ContractRelayResponse.from(saved);
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ContractRelayResponse updateContractRelay(Long contractRelayId, ContractRelayUpdateRequest request) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);

        if (request.getIsActive() != null) {
            if (request.getIsActive()) {
                requireOwnContract(relay);
                relay.activate();
            } else {
                relay.deactivate();
            }
        }

        if (request.getRelayStartDate() != null || request.getRelayEndDate() != null) {
            relay.updatePeriod(request.getRelayStartDate(), request.getRelayEndDate());
        }

        ContractRelayEntity saved = contractRelayRepository.save(relay);
        return ContractRelayResponse.from(saved);
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public void deleteContractRelay(Long contractRelayId) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);

        relay.deactivate();
        contractRelayRepository.save(relay);
    }

    @Transactional
    public void activateContractRelay(Long contractRelayId) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);
        requireOwnContract(relay);
        relay.activate();
        contractRelayRepository.save(relay);
    }

    @Transactional
    public void deactivateContractRelay(Long contractRelayId) {
        ContractRelayEntity relay = findRelayInInstitution(contractRelayId);
        relay.deactivate();
        contractRelayRepository.save(relay);
    }

    private void requireOwnContract(ContractRelayEntity relay) {
        if (!Boolean.TRUE.equals(relay.getIsActive())) {
            contractService.requireContract(relay.getContractEntity().getContractCode());
        }
    }

    private ContractRelayEntity findRelayInInstitution(Long contractRelayId) {
        return contractRelayRepository.findByRelayIdInInstitution(contractRelayId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("연결을 찾을 수 없습니다. ID: " + contractRelayId));
    }
}
