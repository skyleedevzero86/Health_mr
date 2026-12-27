package com.sleekydz86.finance.timeline;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record TimelineEvent(
        @Schema(description = "업무 종류") TimelineType type,
        @Schema(description = "업무 종류 이름") String typeLabel,
        @Schema(description = "일어난 시각") LocalDateTime occurredAt,
        @Schema(description = "내용") String title,
        @Schema(description = "업무별 상태 코드") String status,
        @Schema(description = "업무 안에서의 번호") String refId,
        @Schema(description = "수납의 본인 부담금이 아직 정해지지 않았으면 참. 상태 코드는 그대로 두며 수납이 아닌 업무는 항상 거짓") boolean amountUndecided) {
}
