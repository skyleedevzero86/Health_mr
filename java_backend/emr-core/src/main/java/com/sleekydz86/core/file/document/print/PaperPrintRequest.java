package com.sleekydz86.core.file.document.print;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PaperPrintRequest(
        @Schema(description = "이번에 출력할 문서 목록. 한 번에 20장까지")
        @NotEmpty(message = "출력할 문서를 골라 주세요.")
        @Size(max = 20, message = "한 번에 20장까지 출력할 수 있습니다.")
        List<@NotNull(message = "출력할 문서를 확인해 주세요.") @Valid Paper> papers
) {
    public record Paper(
            @Schema(description = "문서 종류. RECEIPT 영수증, PRESCRIPTION 처방전, CERTIFICATE 진단서")
            @NotNull(message = "문서 종류를 골라 주세요.")
            PaperKind kind,
            @Schema(description = "문서 번호. 영수증은 수납 번호이고 처방전은 처방 번호이고 진단서는 증명서 번호")
            @NotNull(message = "문서 번호를 넣어 주세요.")
            @Positive(message = "문서 번호가 올바르지 않습니다.")
            Long number
    ) {
    }
}
