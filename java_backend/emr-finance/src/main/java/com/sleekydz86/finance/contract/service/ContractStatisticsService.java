package com.sleekydz86.finance.contract.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.contract.dto.ContractStatistics;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class ContractStatisticsService {

    private final ContractRelayRepository contractRelayRepository;

    public ContractStatistics getContractStatistics() {
        String institution = TenantContext.requireTenantId();
        List<ContractRelayEntity> relays = contractRelayRepository.findAllInInstitution(institution).stream()
                .filter(r -> r.getContractEntity() != null && institution.equals(r.getContractEntity().getInttCd()))
                .toList();

        Map<Long, Long> patientCountByContract = relays.stream()
                .filter(r -> r.getContractEntity() != null && r.isActive())
                .collect(Collectors.groupingBy(
                        r -> r.getContractEntity().getContractCode(),
                        Collectors.counting()
                ));

        Map<Long, Long> discountAmountByContract = new HashMap<>();

        Map<Long, Long> usageFrequencyByContract = relays.stream()
                .filter(r -> r.getContractEntity() != null && r.isActive())
                .collect(Collectors.groupingBy(
                        r -> r.getContractEntity().getContractCode(),
                        Collectors.counting()
                ));

        return ContractStatistics.builder()
                .patientCountByContract(patientCountByContract)
                .discountAmountByContract(discountAmountByContract)
                .usageFrequencyByContract(usageFrequencyByContract)
                .build();
    }

}

