package com.sleekydz86.finance.payment.dto;

import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import java.time.LocalDate;
import java.util.Map;

@Builder
@Getter
public class PeriodPaymentStatistics {
    private LocalDate startDate;
    private LocalDate endDate;
    private Long count;
    private Long totalAmount;
    private Long paidAmount;
    private Map<PaymentMethod, Long> methodStatistics;
    @Schema(description = "상태별 건수. 본인 부담금이 정해지지 않은 수납은 넣지 않는다")
    private Map<PaymentStatus, Long> statusStatistics;
    @Schema(description = "본인 부담금이 정해지지 않은 수납 건수. 상태별 건수와 더하면 전체 건수가 된다")
    private Long amountUndecidedCount;
    private Map<Long, Long> patientStatistics;
}

