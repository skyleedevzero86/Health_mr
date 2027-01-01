package com.sleekydz86.finance.contract.service;

import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.finance.contract.dto.ContractDetailResponse;
import com.sleekydz86.finance.contract.dto.ContractRequest;
import com.sleekydz86.finance.contract.dto.ContractResponse;
import com.sleekydz86.finance.contract.dto.ContractUpdateRequest;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import com.sleekydz86.finance.contract.repository.ContractRepository;
import com.sleekydz86.finance.type.ContractStatus;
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
public class ContractService implements BaseService<ContractEntity, Long> {

    private final ContractRepository contractRepository;
    private final ContractRelayRepository contractRelayRepository;

    public ContractEntity requireContract(Long contractCode) {
        return TenantGuard.requireOwned(contractRepository.findByContractCode(contractCode).orElse(null),
                "계약처를 찾을 수 없습니다. Code: " + contractCode);
    }

    public List<ContractEntity> getContractsForExport() {
        return contractRepository.findAllByInttCdOrderByContractCode(TenantContext.requireTenantId());
    }

    public ContractResponse getContractByCode(Long contractCode) {
        ContractEntity contract = requireContract(contractCode);
        return ContractResponse.from(contract);
    }

    public ContractDetailResponse getContractDetailByCode(Long contractCode) {
        ContractEntity contract = requireContract(contractCode);
        return ContractDetailResponse.from(contract);
    }

    public Page<ContractResponse> getAllContracts(Pageable pageable) {
        Page<ContractEntity> contracts = contractRepository.findByInttCd(TenantContext.requireTenantId(), StablePage.of(pageable, ContractEntity.class, "contractCode"));
        return contracts.map(ContractResponse::from);
    }

    public Page<ContractResponse> getContractsByStatus(ContractStatus status, Pageable pageable) {
        Page<ContractEntity> contracts = contractRepository.findByContractStatusAndInttCd(status, TenantContext.requireTenantId(), StablePage.of(pageable, ContractEntity.class, "contractCode"));
        return contracts.map(ContractResponse::from);
    }

    public List<ContractResponse> searchContracts(String keyword) {
        List<ContractEntity> contracts = contractRepository.searchContracts(keyword, ContractStatus.ACTIVE, TenantContext.requireTenantId());
        return contracts.stream().map(ContractResponse::from).collect(Collectors.toList());
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ContractResponse createContract(ContractRequest request) {
        TenantContext.requireTenantId();

        validateNotDuplicate(contractRepository.existsByContractCode(request.getContractCode()),
                "이미 존재하는 계약처 코드입니다: " + request.getContractCode());

        if (request.getContractDiscount() != null) {
            if (request.getContractDiscount() < 0 || request.getContractDiscount() > 100) {
                throw new BusinessException("할인율은 0 이상 100 이하여야 합니다.");
            }
        }

        ContractEntity contract = ContractEntity.builder()
                .contractCode(request.getContractCode())
                .contractName(request.getContractName())
                .contractRelationship(request.getContractRelationship())
                .contractTelephone(request.getContractTelephone() != null ? PhoneNumber.of(request.getContractTelephone()) : null)
                .contractDiscount(request.getContractDiscount())
                .contractStatus(ContractStatus.ACTIVE)
                .contractManager(request.getContractManager())
                .contractManagerTel(request.getContractManagerTel() != null ? PhoneNumber.of(request.getContractManagerTel()) : null)
                .contractManagerEmail(managerEmail(request.getContractManagerEmail(), null))
                .build();

        ContractEntity saved = contractRepository.save(contract);
        return ContractResponse.from(saved);
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ContractResponse updateContract(Long contractCode, ContractUpdateRequest request) {
        ContractEntity contract = requireContract(contractCode);

        if (request.getContractCode() != null && !contract.getContractCode().equals(request.getContractCode())) {
            throw new BusinessException("계약처 코드는 바꿀 수 없습니다. 새 코드로 다시 등록해 주세요.");
        }

        if (request.getContractDiscount() != null) {
            if (request.getContractDiscount() < 0 || request.getContractDiscount() > 100) {
                throw new BusinessException("할인율은 0 이상 100 이하여야 합니다.");
            }
            contract.updateDiscount(request.getContractDiscount());
        }

        if (request.getContractName() != null) {
            contract.updateContractName(request.getContractName());
        }
        if (request.getContractRelationship() != null) {
            contract.updateContractRelationship(request.getContractRelationship());
        }
        if (request.getContractTelephone() != null) {
            contract.updateContractTelephone(PhoneNumber.of(request.getContractTelephone()));
        }
        if (request.getContractManager() != null || request.getContractManagerTel() != null || request.getContractManagerEmail() != null) {
            PhoneNumber managerTel = request.getContractManagerTel() != null ? PhoneNumber.of(request.getContractManagerTel()) : contract.getContractManagerTel();
            Email managerEmail = managerEmail(request.getContractManagerEmail(), contract.getContractManagerEmail());
            contract.updateManager(
                    request.getContractManager() != null ? request.getContractManager() : contract.getContractManager(),
                    managerTel,
                    managerEmail
            );
        }

        ContractEntity saved = contractRepository.save(contract);
        return ContractResponse.from(saved);
    }

    private static Email managerEmail(String value, Email before) {
        if (value == null) {
            return before;
        }
        try {
            return Email.of(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("담당자 이메일을 확인해 주세요. " + e.getMessage(), e);
        }
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public void deleteContract(Long contractCode) {
        ContractEntity contract = requireContract(contractCode);

        List<ContractRelayEntity> relays =
                contractRelayRepository.findByContractEntity_ContractCode(contractCode);
        if (!relays.isEmpty()) {
            throw new BusinessException("사용 중인 계약처는 삭제할 수 없습니다.");
        }

        contract.updateContractStatus(ContractStatus.INACTIVE);
        contractRepository.save(contract);
    }

    @Transactional
    public void activateContract(Long contractCode) {
        ContractEntity contract = requireContract(contractCode);
        contract.updateContractStatus(ContractStatus.ACTIVE);
        contractRepository.save(contract);
    }

    @Transactional
    public void deactivateContract(Long contractCode) {
        ContractEntity contract = requireContract(contractCode);
        contract.updateContractStatus(ContractStatus.INACTIVE);
        contractRepository.save(contract);
    }
}

