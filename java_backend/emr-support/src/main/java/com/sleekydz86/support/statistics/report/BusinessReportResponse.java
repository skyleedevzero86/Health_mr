package com.sleekydz86.support.statistics.report;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitCount;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "병원 업무 보고")
public record BusinessReportResponse(
        @Schema(description = "기간 단위") StatisticsUnit unit,
        @Schema(description = "시작일") LocalDate startDate,
        @Schema(description = "종료일") LocalDate endDate,
        @Schema(description = "합계") VisitCount total,
        @Schema(description = "진료과마다 한 줄. 접수가 많은 순서") List<VisitCount> departments,
        @Schema(description = "의사마다 한 줄. 의사별 주소에서만 채운다") List<Doctor> doctors,
        @Schema(description = "일별에서 09시부터 18시 밖이라 넣지 않은 접수 건수") long outsideHours,
        @Schema(description = "통계 자료를 언제까지 모았는지") StatisticsReflection reflection) {

    @Schema(description = "의사 한 사람의 하루나 기간")
    public record Doctor(
            @Schema(description = "성명") String name,
            @Schema(description = "일별은 출근과 퇴근 시각. 다른 단위는 근무한 날의 수. 출근 기록이 없으면 비어 있다") String work,
            @Schema(description = "진료 완료 건수") long completed,
            @Schema(description = "완료하거나 끝난 진료의 시간을 모두 더한 분") long treatmentMinutes,
            @Schema(description = "접수부터 진료 시작까지 평균 분. 자료가 없으면 비어 있다") Long waitMinutes) {
    }
}
