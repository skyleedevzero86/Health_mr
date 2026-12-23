package com.sleekydz86.finance;

import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContractDiscountInstitutionTest {

    @Mock ContractRelayRepository contractRelayRepository;
    @InjectMocks PaymentCalculationService calculation;

    private ContractRelayEntity relay(String contractInstitution, long discount) {
        PatientEntity patient = mock(PatientEntity.class);
        lenient().when(patient.getInttCd()).thenReturn("T001");
        ContractEntity contract = mock(ContractEntity.class);
        lenient().when(contract.getInttCd()).thenReturn(contractInstitution);
        lenient().when(contract.getContractDiscount()).thenReturn(discount);
        ContractRelayEntity relay = mock(ContractRelayEntity.class);
        lenient().when(relay.getPatientEntity()).thenReturn(patient);
        lenient().when(relay.getContractEntity()).thenReturn(contract);
        return relay;
    }

    private Long discount(ContractRelayEntity... relays) {
        when(contractRelayRepository.findActiveContractRelaysByPatientNo(3L)).thenReturn(List.of(relays));
        return ReflectionTestUtils.invokeMethod(calculation, "findContractDiscountRate", 3L);
    }

    @Test
    @DisplayName("다른 병원 계약처의 할인은 쓰지 않고 환자 병원의 계약처 할인을 쓴다")
    void ignoresContractOfOtherInstitution() {
        // given
        ContractRelayEntity foreign = relay("T002", 30);
        ContractRelayEntity own = relay("T001", 10);

        // when
        Long mixed = discount(foreign, own);
        Long foreignOnly = discount(foreign);

        // then
        assertThat(mixed).isEqualTo(10L);
        assertThat(foreignOnly).isZero();
    }

    @Test
    @DisplayName("소속이 정해지지 않은 옛 계약처에 이미 연결된 환자의 할인은 그대로 유지한다")
    void keepsDiscountOfUnassignedContract() {
        // given
        ContractRelayEntity unassigned = relay(null, 5);

        // when
        Long rate = discount(unassigned);

        // then
        assertThat(rate).isEqualTo(5L);
    }
}
