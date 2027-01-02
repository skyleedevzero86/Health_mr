package com.sleekydz86.emrclinical.prescription.dur.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "병용금기 자료 한 쪽")
public record ContraindicationPage(
        @Schema(description = "병용금기 자료를 들여놓았는지. false 면 결과가 없는 것이 아니라 아직 확인할 자료가 없는 것이다") boolean dataLoaded,
        @Schema(description = "이 쪽의 자료") List<ContraindicationRow> content,
        @Schema(description = "쪽 번호. 0부터 센다") int number,
        @Schema(description = "한 쪽의 건수") int size,
        @Schema(description = "다음 쪽이 있는지") boolean hasNext) {
}
