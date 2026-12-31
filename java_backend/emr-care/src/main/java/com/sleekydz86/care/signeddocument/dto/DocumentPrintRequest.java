package com.sleekydz86.care.signeddocument.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DocumentPrintRequest(
        @Schema(description = "함께 출력할 발급 문서 번호. 적은 순서대로 묶는다")
        @NotEmpty(message = "출력할 문서를 골라 주세요.")
        @Size(max = 20, message = "한 번에 20건까지 출력할 수 있습니다.") List<@NotNull(message = "문서 번호가 비어 있습니다.") Long> signedIds
) {
}
