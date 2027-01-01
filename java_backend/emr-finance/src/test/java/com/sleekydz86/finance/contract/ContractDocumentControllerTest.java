package com.sleekydz86.finance.contract;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.finance.contract.controller.ContractDocumentController;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.service.ContractService;
import com.sleekydz86.finance.type.ContractStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ContractDocumentControllerTest {

    private final ContractService contracts = mock();
    private final AuditService audits = mock();
    private final ContractDocumentController controller = new ContractDocumentController(contracts, new DocumentExporter(), audits);

    @ParameterizedTest
    @ValueSource(strings = {"xlsx", "pdf", "hwp", "docx"})
    @DisplayName("계약처 목록은 네 형식으로 주고 빈 값이 있는 계약처도 넣으며 받은 사람을 기록한다")
    void givesEveryFormat(String format) throws Exception {
        // given
        ContractEntity contract = mock();
        when(contract.getContractCode()).thenReturn(301L);
        when(contract.getContractName()).thenReturn("한빛상사");
        when(contract.getContractStatus()).thenReturn(ContractStatus.INACTIVE);
        when(contracts.getContractsForExport()).thenReturn(List.of(contract));
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        controller.contracts(7L, format, response);

        // then
        assertThat(response.getContentAsByteArray()).isNotEmpty();
        assertThat(response.getHeader("Content-Disposition")).endsWith("." + format);
        verify(audits).logRead(7L, "Contract", "export:" + format + ":all", null);
    }

    @Test
    @DisplayName("3,000건이 넘으면 만들지 않고 알리며 기록도 남기지 않는다")
    void refusesTooMany() {
        // given
        when(contracts.getContractsForExport()).thenReturn(Collections.nCopies(3001, mock(ContractEntity.class)));

        // when
        assertThatThrownBy(() -> controller.contracts(7L, "pdf", new MockHttpServletResponse())).isInstanceOf(ValidationException.class);

        // then
        verifyNoInteractions(audits);
    }
}
