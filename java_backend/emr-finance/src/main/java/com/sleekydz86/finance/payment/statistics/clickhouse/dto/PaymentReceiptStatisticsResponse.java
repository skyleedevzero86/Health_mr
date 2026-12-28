package com.sleekydz86.finance.payment.statistics.clickhouse.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;
import java.util.function.ToLongFunction;

@Schema(description = "실제 수납액과 환불액")
public record PaymentReceiptStatisticsResponse(
        @Schema(description = "거래한 날마다 센 값. 거래도 0원 완납도 없는 날은 나오지 않는다") List<Day> days,
        @Schema(description = "앞선 거래를 확인할 수 없어 그 금액을 뺀 옛 수납 건수. 조회 기간과 상관없이 병원 전체이고 하루 한 번 다시 센다") long recordMissingCount,
        @Schema(description = "완료한 때를 몰라 날짜별 건수에 넣지 못한 0원 완납 건수. 조회 기간과 상관없이 병원 전체이고 하루 한 번 다시 센다") long zeroPaidUndatedCount) {

    @Schema(description = "수납 거래 건수. 한 환자가 두 번 나눠 내면 2건이다")
    public long getReceivedCount() {
        return sum(Day::receivedCount);
    }

    @Schema(description = "실제 수납액. 환불액을 빼기 전의 값이다")
    public long getReceivedAmount() {
        return sum(Day::receivedAmount);
    }

    @Schema(description = "환불 건수")
    public long getRefundedCount() {
        return sum(Day::refundedCount);
    }

    @Schema(description = "환불액")
    public long getRefundedAmount() {
        return sum(Day::refundedAmount);
    }

    @Schema(description = "순수납액. 실제 수납액에서 환불액을 뺀 값이라 0보다 작을 수 있다")
    public long getNetAmount() {
        return getReceivedAmount() - getRefundedAmount();
    }

    @Schema(description = "0원 완납 건수. 받은 돈이 없어 수납 거래 건수에는 들어가지 않는다")
    public long getZeroPaidCount() {
        return sum(Day::zeroPaidCount);
    }

    private long sum(ToLongFunction<Day> value) {
        return days.stream().mapToLong(value).sum();
    }

    @Schema(description = "하루의 실제 수납액과 환불액")
    public record Day(
            @Schema(description = "거래한 날. 0원 완납은 수납을 완료한 날") LocalDate metricDate,
            @Schema(description = "수납 거래 건수") long receivedCount,
            @Schema(description = "그날 실제로 받은 돈") long receivedAmount,
            @Schema(description = "환불 건수") long refundedCount,
            @Schema(description = "그날 돌려준 돈. 받은 날의 수납액은 줄이지 않는다") long refundedAmount,
            @Schema(description = "0원 완납 건수") long zeroPaidCount) {

        @Schema(description = "순수납액. 앞서 받은 돈을 그날 돌려주면 0보다 작을 수 있다")
        public long getNetAmount() {
            return receivedAmount - refundedAmount;
        }
    }
}
