package com.sleekydz86.emrclinical.reservation.dto;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "예약 변경 취소 통계")
public record ReservationChangeStatisticsResponse(
        @Schema(description = "예약이 있는 날마다 한 줄. 빠른 날짜부터") List<Day> days,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {

    @Schema(description = "예약한 날 하루")
    public record Day(
            @Schema(description = "예약일") LocalDate date,
            @Schema(description = "변경과 취소를 모두 더한 예약 건수") long total,
            @Schema(description = "취소하지 않은 예약 가운데 한 번이라도 옮긴 건수") long changed,
            @Schema(description = "취소한 건수") long cancelled) {
    }
}
