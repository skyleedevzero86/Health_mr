package com.sleekydz86.support.statistics.category;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "유형별 통계")
public record CategoryStatisticsResponse(
        @Schema(description = "통계 종류") StatisticsCategory category,
        @Schema(description = "통계 종류 이름") String categoryName,
        @Schema(description = "무엇을 기준으로 세었는지") String basis,
        @Schema(description = "기간 단위") StatisticsUnit unit,
        @Schema(description = "시작일") LocalDate startDate,
        @Schema(description = "종료일") LocalDate endDate,
        @Schema(description = "유형마다 한 칸. 상태는 정해진 순서이고 이름은 많은 순서") List<Type> types,
        @Schema(description = "시간이나 날짜나 달마다 한 줄") List<Row> rows,
        @Schema(description = "모든 유형을 더한 건수") long total,
        @Schema(description = "일별에서 09시부터 18시 밖이라 넣지 않은 건수") long outsideHours,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {

    @Schema(description = "유형 하나")
    public record Type(
            @Schema(description = "유형 이름") String name,
            @Schema(description = "그래프 색") String color,
            @Schema(description = "이 유형의 건수") long total) {
    }

    @Schema(description = "유형별 통계 한 줄")
    public record Row(
            @Schema(description = "시간이나 날짜나 달") String label,
            @Schema(description = "유형 순서대로 적은 건수") List<Long> counts,
            @Schema(description = "이 줄을 더한 건수") long total) {
    }
}
