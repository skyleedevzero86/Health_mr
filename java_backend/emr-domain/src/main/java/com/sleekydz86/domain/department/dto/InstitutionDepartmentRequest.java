package com.sleekydz86.domain.department.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record InstitutionDepartmentRequest(
        @Schema(description = "우리 병원에서 쓰면 참 쓰지 않으면 거짓")
        @NotNull(message = "사용 여부를 골라 주세요.") Boolean active) {
}
