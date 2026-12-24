package com.sleekydz86.support.attendance.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LeaveCancelRequest(
        @NotBlank(message = "취소 사유를 입력해 주세요.")
        @Size(max = 200, message = "취소 사유는 200자까지 적을 수 있습니다.") String reason) {
}
