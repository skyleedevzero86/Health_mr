package com.sleekydz86.domain.user.dto;

import jakarta.validation.constraints.NotBlank;

public record LicenseConfirmRequest(
        @NotBlank(message = "비밀번호를 입력해 주세요.")
        String password
) {
    @Override
    public String toString() {
        return "LicenseConfirmRequest";
    }
}
