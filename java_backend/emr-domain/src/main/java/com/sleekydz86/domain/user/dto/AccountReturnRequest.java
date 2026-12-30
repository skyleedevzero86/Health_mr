package com.sleekydz86.domain.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

public record AccountReturnRequest(
        @Schema(description = "새 사원번호. 타 병원 이직이나 본인 탈퇴로 정지된 직원이 돌아올 때만 넣는다")
        @Size(max = 30, message = "사원번호는 30자까지 적을 수 있습니다.")
        String employeeNo
) {
}
