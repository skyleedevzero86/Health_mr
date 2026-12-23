package com.sleekydz86.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record InstitutionSwitchRequest(
        @NotBlank(message = "병원을 선택해 주세요.") @Size(max = 50) String institutionCode,
        @NotBlank(message = "갱신 토큰이 필요합니다.") String refreshToken) {
}
