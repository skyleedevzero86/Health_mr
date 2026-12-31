package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record StaffInviteItem(
        @Schema(description = "초대코드를 가리키는 값. 이 값으로는 가입할 수 없다") String inviteId,
        @Schema(description = "ACTIVE 사용 가능. USED 사용 완료. CANCELLED 취소. EXPIRED 만료. UNAVAILABLE 가입 처리 중이거나 보관된 코드가 없어짐") Status status,
        @Schema(description = "발급한 시각") LocalDateTime issuedAt,
        @Schema(description = "이 시각이 지나면 쓸 수 없다") LocalDateTime expiresAt,
        @Schema(description = "발급한 사람 이름") String issuedByName,
        @Schema(description = "사용하거나 취소한 시각") LocalDateTime closedAt,
        @Schema(description = "가입한 사람이나 취소한 사람 이름") String closedByName,
        @Schema(description = "취소한 까닭") String reason) {

    public enum Status {
        ACTIVE, USED, CANCELLED, EXPIRED, UNAVAILABLE
    }
}
