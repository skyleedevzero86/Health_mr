package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StaffInviteCancelRequest(
        @Schema(description = "취소하는 까닭")
        @NotBlank(message = "취소 사유를 입력해 주세요.")
        @Size(max = 200)
        String reason) {
}
