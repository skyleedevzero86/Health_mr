package com.sleekydz86.finance.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record OpenPaymentCounts(
        @Schema(description = "금액이 정해졌고 아직 받은 돈이 없는 수납 건수") Long unpaidCount,
        @Schema(description = "금액이 정해졌고 일부만 받은 수납 건수") Long partialCount,
        @Schema(description = "본인 부담금이 정해지지 않은 수납 건수. 미수납과 일부 수납에는 들어가지 않는다") Long amountUndecidedCount) {
}
