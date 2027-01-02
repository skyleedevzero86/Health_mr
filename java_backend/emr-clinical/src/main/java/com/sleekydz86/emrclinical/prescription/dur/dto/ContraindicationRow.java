package com.sleekydz86.emrclinical.prescription.dur.dto;

import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

@Schema(description = "함께 먹으면 안 되는 약 한 쌍")
public record ContraindicationRow(
        @Schema(description = "자료 번호") Long id,
        @Schema(description = "첫째 약의 제품 코드") String productCodeA,
        @Schema(description = "첫째 약의 이름") String productNameA,
        @Schema(description = "둘째 약의 제품 코드") String productCodeB,
        @Schema(description = "둘째 약의 이름") String productNameB,
        @Schema(description = "고시 번호") String noticeNo,
        @Schema(description = "적용 시작일") LocalDate appliedDate,
        @Schema(description = "함께 먹으면 안 되는 까닭") String reason) {

    public static ContraindicationRow of(DurContraindicationEntity pair) {
        return new ContraindicationRow(pair.getId(), pair.getProductCodeA(), pair.getProductNameA(), pair.getProductCodeB(),
                pair.getProductNameB(), pair.getNoticeNo(), pair.getAppliedDate(), pair.getReason());
    }
}
