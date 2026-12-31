package com.sleekydz86.domain.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record EmailCodeRequest(
        @NotBlank(message = "이메일을 입력해 주세요.")
        @Pattern(regexp = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "유효한 이메일을 입력해주세요.")
        @Size(max = 100)
        String email,
        @NotBlank(message = "지금 비밀번호를 입력해 주세요.")
        @Size(max = 100)
        String currentPassword) {

    @Override
    public String toString() {
        return "EmailCodeRequest[가림]";
    }
}
