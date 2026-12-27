package com.sleekydz86.emrclinical.treatment.statistics.daily;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

@Schema(description = "하루 진료 건수")
public record DailyTreatmentCountResponse(
        @Schema(description = "진료를 등록한 날") LocalDate date,
        @Schema(description = "모든 상태를 더한 건수") long totalCount,
        @Schema(description = "진료 대기 건수") long pendingCount,
        @Schema(description = "진료 중 건수") long inProgressCount,
        @Schema(description = "진료 완료 건수") long completedCount,
        @Schema(description = "진료 취소 건수") long cancelledCount,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {
}
