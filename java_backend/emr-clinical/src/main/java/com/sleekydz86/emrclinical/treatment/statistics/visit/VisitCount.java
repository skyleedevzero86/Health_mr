package com.sleekydz86.emrclinical.treatment.statistics.visit;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "진료 통계 한 줄")
public record VisitCount(
        @Schema(description = "시간이나 날짜나 진료과나 의사 이름") String label,
        @Schema(description = "의사별 줄의 진료과. 다른 줄은 비어 있다") String department,
        @Schema(description = "접수 건수. 진료 완료와 미완료와 취소를 더한 값과 같다") long received,
        @Schema(description = "진료 완료 건수") long completed,
        @Schema(description = "아직 끝나지 않은 건수") long unfinished,
        @Schema(description = "접수나 진료가 취소된 건수") long cancelled,
        @Schema(description = "접수 가운데 진료 완료의 비율. 접수가 없으면 비어 있다") Double completionRate,
        @Schema(description = "접수부터 진료 시작까지 평균 분. 자료가 없으면 비어 있다") Long waitMinutes,
        @Schema(description = "진료 시작부터 끝까지 평균 분. 자료가 없으면 비어 있다") Long treatmentMinutes) {

    static VisitCount of(String label, String department, VisitTally tally) {
        return new VisitCount(label, department, tally.received(), tally.completed(),
                tally.received() - tally.completed() - tally.cancelled(), tally.cancelled(),
                tally.received() == 0 ? null : Math.round(tally.completed() * 1000.0 / tally.received()) / 10.0,
                minutes(tally.waitSeconds(), tally.waited()), minutes(tally.treatmentSeconds(), tally.treated()));
    }

    static Long minutes(long seconds, long count) {
        return count == 0 ? null : Math.round(seconds / 60.0 / count);
    }
}
