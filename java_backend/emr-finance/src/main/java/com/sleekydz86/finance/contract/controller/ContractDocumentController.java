package com.sleekydz86.finance.contract.controller;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.core.file.document.ListDocumentService;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.service.ContractService;
import com.sleekydz86.finance.type.ContractStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Tag(name = "계약처")
@RestController
@RequestMapping("/api/contract")
@RequiredArgsConstructor
public class ContractDocumentController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final List<DocumentColumn> COLUMNS = List.of(DocumentColumn.center("계약처코드", 20), DocumentColumn.left("계약처명", 34),
            DocumentColumn.center("계약관계", 24), DocumentColumn.center("전화번호", 27), DocumentColumn.right("할인율", 15),
            DocumentColumn.center("계약상태", 19), DocumentColumn.center("담당자", 20), DocumentColumn.center("담당자전화", 27),
            DocumentColumn.left("담당자이메일", 44), DocumentColumn.center("생성일시", 30));

    private final ContractService contractService;
    private final DocumentExporter documentExporter;
    private final AuditService auditService;

    @Operation(summary = "계약처 목록 문서 내려받기",
            description = "엑셀이나 PDF 나 한글이나 워드 문서로 준다. 사용 중지한 계약처도 넣는다. "
                    + "한 번에 3,000건까지 만들고 누가 받았는지 조회 기록을 남긴다")
    @GetMapping("/document")
    @AuthRole({"STAFF", "ADMIN"})
    public void contracts(
            @AuthUser Long userId,
            @Parameter(description = "xlsx, pdf, hwp, docx 가운데 하나") @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        List<ContractEntity> contracts = contractService.getContractsForExport();
        if (contracts.size() > ListDocumentService.MAX_ROWS) {
            throw new ValidationException(String.format("한 번에 %,d건까지만 문서로 만들 수 있습니다.", ListDocumentService.MAX_ROWS));
        }
        auditService.logRead(userId, "Contract", "export:" + chosen.extension() + ":all", null);
        documentExporter.send(new DocumentTable("계약처 목록", "전체 계약처", String.format("[총 %,d건]", contracts.size()), COLUMNS,
                contracts.stream().map(ContractDocumentController::cells).toList(), null, null), chosen, "계약처목록_" + LocalDate.now(), response);
    }

    private static List<DocumentCell> cells(ContractEntity contract) {
        return List.of(DocumentCell.id(contract.getContractCode()), DocumentCell.text(contract.getContractName()),
                DocumentCell.text(contract.getContractRelationship()), DocumentCell.text(contract.getContractTelephoneValue()),
                DocumentCell.text((contract.getContractDiscount() == null ? 0 : contract.getContractDiscount()) + "%"),
                DocumentCell.text(status(contract.getContractStatus())), DocumentCell.text(contract.getContractManager()),
                DocumentCell.text(contract.getContractManagerTelValue()), DocumentCell.text(contract.getContractManagerEmailValue()),
                DocumentCell.text(contract.getCreatedDate() == null ? null : contract.getCreatedDate().format(TIME)));
    }

    private static String status(ContractStatus status) {
        return status == null ? null : switch (status) {
            case ACTIVE -> "사용 중";
            case INACTIVE -> "사용 중지";
            case SUSPENDED -> "보류";
        };
    }
}
