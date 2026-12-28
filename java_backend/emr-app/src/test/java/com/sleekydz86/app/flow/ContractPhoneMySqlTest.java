package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.contract.dto.ContractRequest;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.repository.ContractRepository;
import com.sleekydz86.finance.contract.service.ContractService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledOnMySqlTarget
class ContractPhoneMySqlTest extends ConsistencyMySqlTestSupport {

    @Autowired
    private ContractService contractService;
    @Autowired
    private ContractRepository contractRepository;

    @Test
    @DisplayName("계약처와 담당자 전화번호를 넣어도 저장되고 데이터베이스에는 번호가 그대로 보이지 않는다")
    void phoneNumbersAreStoredEncrypted() {
        // given
        ContractRequest request = new ContractRequest(7001L, "한빛 산업", "협약", "02-6200-1111", 10L, "남도현",
                "010-6200-2222", "manager@example.com");

        // when
        contractService.createContract(request);

        // then
        List<String> stored = jdbc.queryForObject("SELECT contract_telephone, contract_manager_tel FROM contract WHERE contract_code = 7001",
                (row, index) -> List.of(row.getString(1), row.getString(2)));
        ContractEntity read = contractRepository.findById(7001L).orElseThrow();
        assertThat(stored).allSatisfy(value -> assertThat(value).doesNotContain("6200").hasSizeGreaterThan(20));
        assertThat(read.getContractTelephone().getValue().replace("-", "")).isEqualTo("0262001111");
        assertThat(read.getContractManagerTel().getValue().replace("-", "")).isEqualTo("01062002222");
    }
}
