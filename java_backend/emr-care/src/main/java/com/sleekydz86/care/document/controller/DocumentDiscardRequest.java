package com.sleekydz86.care.document.controller;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DocumentDiscardRequest(
        @Schema(description = "폐기 사유")
        @NotBlank(message = "폐기 사유를 입력해 주세요.")
        @Size(max = 200, message = "폐기 사유는 200자까지 입력할 수 있습니다.") String reason
) {
}
