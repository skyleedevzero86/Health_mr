package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "진료 통계")
public record VisitStatisticsResponse(
        @Schema(description = "기간 단위") StatisticsUnit unit,
        @Schema(description = "시작일") LocalDate startDate,
        @Schema(description = "종료일") LocalDate endDate,
        @Schema(description = "고른 진료과. 전체면 비어 있다") String department,
        @Schema(description = "이 기간에 접수가 있는 진료과 이름") List<String> departmentNames,
        @Schema(description = "합계") VisitCount total,
        @Schema(description = "시간이나 날짜나 달마다 한 줄") List<VisitCount> periods,
        @Schema(description = "진료과마다 한 줄. 접수가 많은 순서") List<VisitCount> departments,
        @Schema(description = "일별에서 09시부터 18시 밖이라 넣지 않은 접수 건수") long outsideHours,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {
}
