package com.sleekydz86.domain.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LicenseCloseRequest(
        @NotBlank(message = "사유를 입력해 주세요.")
        @Size(max = 200, message = "사유는 200자까지 입력해 주세요.")
        String reason
) {
}
