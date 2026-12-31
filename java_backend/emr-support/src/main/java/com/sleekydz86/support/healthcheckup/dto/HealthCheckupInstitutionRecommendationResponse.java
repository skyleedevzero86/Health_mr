package com.sleekydz86.support.healthcheckup.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class HealthCheckupInstitutionRecommendationResponse {
    private Long institutionId;
    private String institutionName;
    private String institutionType;
    private String address;
    private String sido;
    private String sigungu;
    private Double latitude;
    private Double longitude;
    private String phoneNumber;
    @Schema(description = "실제 거리가 아니라 주소의 시도와 시군구가 같은지로 매긴 가까운 정도. 작을수록 가깝다")
    private Double distance;
    private Double recommendationScore;
}

