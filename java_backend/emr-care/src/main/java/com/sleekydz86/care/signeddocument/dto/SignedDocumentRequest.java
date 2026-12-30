package com.sleekydz86.care.signeddocument.dto;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record SignedDocumentRequest(
        @NotNull(message = "문서 종류를 골라 주세요.") SignedDocumentKind kind,
        @NotNull(message = "문서 번호가 필요합니다.") Long sourceId,
        @NotNull(message = "미리보기를 먼저 확인해 주세요.")
        @Pattern(regexp = "^[0-9a-f]{64}$", message = "미리보기를 먼저 확인해 주세요.") String contentSha256,
        @NotNull(message = "미리보기를 먼저 확인해 주세요.") Long signatureId
) {
}
