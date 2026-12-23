package com.sleekydz86.emrclinical.checkin.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AssignmentReassignRequest(
        @NotNull(message = "담당 의사를 선택해 주세요.") Long doctorId,
        @Size(max = 200, message = "사유는 200자 이내로 입력해 주세요.") String reason) {
}
