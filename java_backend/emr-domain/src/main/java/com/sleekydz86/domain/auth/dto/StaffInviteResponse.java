package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record StaffInviteResponse(
        @Schema(description = "한 번만 보여 주는 초대코드. 한 사람만 쓸 수 있다") String inviteCode,
        @Schema(description = "이 시각이 지나면 쓸 수 없다") LocalDateTime expiresAt) {

    @Override
    public String toString() {
        return "StaffInviteResponse[expiresAt=" + expiresAt + "]";
    }
}
