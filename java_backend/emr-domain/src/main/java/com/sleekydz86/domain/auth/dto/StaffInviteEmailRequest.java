package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StaffInviteEmailRequest(
        @Schema(description = "병원 관리자에게 받은 초대코드")
        @NotBlank(message = "초대코드를 입력해 주세요.")
        @Size(max = 30)
        String inviteCode,
        @Schema(description = "인증 코드를 받을 본인 이메일")
        @NotBlank(message = "이메일은 필수항목입니다.")
        @Pattern(regexp = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "유효한 이메일을 입력해주세요.")
        @Size(max = 100)
        String email) {

    @Override
    public String toString() {
        return "StaffInviteEmailRequest[가림]";
    }
}
