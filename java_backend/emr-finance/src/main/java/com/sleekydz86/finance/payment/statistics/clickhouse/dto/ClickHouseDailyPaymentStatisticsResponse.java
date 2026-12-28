package com.sleekydz86.finance.payment.statistics.clickhouse.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;

@Getter
@Builder
public class ClickHouseDailyPaymentStatisticsResponse {

    private LocalDate metricDate;
    private Long paymentCount;
    @Schema(description = "청구 총액. 취소 청구액이 들어 있다")
    private Long totalAmount;
    private Long unpaidAmount;

    @Schema(description = "취소 청구액. 취소한 수납의 청구 총액이며 취소한 날이 아니라 원래 수납 등록일에 센다")
    private Long cancelledAmount;

    @Schema(description = "유효 청구액. 청구 총액에서 취소 청구액을 뺀 값이며 환불해도 줄지 않는다")
    public Long getValidAmount() {
        return totalAmount == null || cancelledAmount == null ? null : totalAmount - cancelledAmount;
    }
}
