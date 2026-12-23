package com.sleekydz86.domain.user.dto;

import jakarta.validation.constraints.NotNull;

public record UserDepartmentRequest(@NotNull(message = "부서를 선택해 주세요.") Long departmentId) {
}
