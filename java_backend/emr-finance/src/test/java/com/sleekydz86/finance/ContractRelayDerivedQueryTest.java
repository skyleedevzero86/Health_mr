package com.sleekydz86.finance;

import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
class ContractRelayDerivedQueryTest {

    @Autowired
    private ContractRelayRepository contractRelayRepository;

    @Test
    @DisplayName("계약 연결의 환자 번호와 계약 코드 이름 기반 쿼리가 모두 오류 없이 실행된다")
    void contractRelayDerivedQueriesRunWithoutError() {
        // given
        Long patientNo = 1L;
        Long contractCode = 1L;
        Map<String, Callable<Object>> calls = new LinkedHashMap<>();
        calls.put("findByPatientEntity_PatientNo(Long)",
                () -> contractRelayRepository.findByPatientEntity_PatientNo(patientNo));
        calls.put("findByPatientEntity_PatientNo(Long, Pageable)",
                () -> contractRelayRepository.findByPatientEntity_PatientNo(patientNo, Pageable.ofSize(10)));
        calls.put("findByPatientEntity_PatientNoAndContractEntity_ContractCode",
                () -> contractRelayRepository.findByPatientEntity_PatientNoAndContractEntity_ContractCode(
                        patientNo, contractCode));
        calls.put("findByContractEntity_ContractCode",
                () -> contractRelayRepository.findByContractEntity_ContractCode(contractCode));
        List<String> failures = new ArrayList<>();

        // when
        calls.forEach((name, call) -> {
            try {
                call.call();
            } catch (Exception exception) {
                Throwable root = exception;
                while (root.getCause() != null) {
                    root = root.getCause();
                }
                failures.add(name + " -> " + root.getClass().getSimpleName() + ": " + root.getMessage());
            }
        });

        // then
        assertThat(calls).hasSize(4);
        assertThat(failures).isEmpty();
    }
}
