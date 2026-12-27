package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "의사별 진료 통계")
public record VisitDoctorStatisticsResponse(
        @Schema(description = "합계") VisitCount total,
        @Schema(description = "의사마다 한 줄. 접수가 많은 순서") List<VisitCount> doctors,
        @Schema(description = "일별에서 09시부터 18시 밖이라 넣지 않은 접수 건수") long outsideHours,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {
}
