package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StaffInviteCodeRequest(
        @Schema(description = "병원 관리자에게 받은 초대코드")
        @NotBlank(message = "초대코드를 입력해 주세요.")
        @Size(max = 30)
        String inviteCode) {

    @Override
    public String toString() {
        return "StaffInviteCodeRequest[가림]";
    }
}
