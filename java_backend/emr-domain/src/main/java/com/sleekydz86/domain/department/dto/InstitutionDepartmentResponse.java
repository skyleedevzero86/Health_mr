package com.sleekydz86.domain.department.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record InstitutionDepartmentResponse(
        Long id,
        String name,
        @Schema(description = "우리 병원에서 지금 쓰는 부서인지") boolean active) {
}
