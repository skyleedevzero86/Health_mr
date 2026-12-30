package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.type.SuspensionReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AccountSuspensionRequest(
        @Schema(description = "정지 사유. LEAVE 휴직 TRANSFER 타 병원 이직 OTHER 기타. WITHDRAWAL 은 본인이 탈퇴할 때만 쓴다")
        @NotNull(message = "정지 사유를 골라 주세요.")
        SuspensionReason reason,
        @Schema(description = "참고할 내용. 병명 같은 민감한 내용은 적지 않는다")
        @Size(max = 200, message = "참고 내용은 200자까지 적을 수 있습니다.")
        String note
) {
}
