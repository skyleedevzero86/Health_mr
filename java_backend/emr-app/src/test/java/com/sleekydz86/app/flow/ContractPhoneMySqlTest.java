package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.finance.contract.dto.ContractRequest;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.repository.ContractRepository;
import com.sleekydz86.finance.contract.service.ContractService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @ParameterizedTest(name = "이메일 {0}자 저장 길이 {1}자")
    @CsvSource({"47,100", "48,104", "49,104", "100,172"})
    @DisplayName("담당자 이메일은 허용하는 가장 긴 길이까지 암호로 저장되고 다시 읽으면 원래 값이다")
    void managerEmailIsStoredUpToMaximumLength(int length, int storedLength) {
        // given
        long code = 7100L + length;
        String email = "m".repeat(length - "@example.com".length()) + "@example.com";

        // when
        contractService.createContract(new ContractRequest(code, "새빛 산업", "협약", null, 10L, "남도현", null, email));

        // then
        String stored = jdbc.queryForObject("SELECT contract_manager_email FROM contract WHERE contract_code = ?", String.class, code);
        assertThat(email).hasSize(length);
        assertThat(stored).hasSize(storedLength).doesNotContain("example");
        assertThat(contractRepository.findById(code).orElseThrow().getContractManagerEmailValue()).isEqualTo(email);
    }

    @Test
    @DisplayName("담당자 이메일이 100자를 넘거나 모양이 틀리면 입력 오류로 알리고 저장하지 않는다")
    void wrongManagerEmailIsRefused() {
        for (String email : List.of("m".repeat(89) + "@example.com", "manager.example.com", " ",
                "남도현@example.com", "manager@한빛병원.com", "mänager@example.com")) {
            // given
            ContractRequest request = new ContractRequest(7201L, "새빛 산업", "협약", null, 10L, "남도현", null, email);

            // when
            var thrown = assertThatThrownBy(() -> contractService.createContract(request));

            // then
            thrown.isInstanceOf(BusinessException.class).hasMessageContaining("담당자 이메일");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM contract WHERE contract_code = 7201", Integer.class)).isZero();
        }
    }
}
