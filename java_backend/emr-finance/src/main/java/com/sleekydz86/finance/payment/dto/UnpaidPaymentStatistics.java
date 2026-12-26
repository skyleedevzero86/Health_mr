package com.sleekydz86.finance.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import java.util.Map;

@Builder
@Getter
public class UnpaidPaymentStatistics {
    @Schema(description = "금액이 정해진 미수납과 일부 수납 건수")
    private Long count;
    @Schema(description = "본인 부담금이 정해지지 않은 수납 건수. 미납 건수에는 들어가지 않는다")
    private Long amountUndecidedCount;
    private Long totalUnpaidAmount;
    private Map<Long, Long> patientStatistics;
}

