package com.sleekydz86.support.examination.journal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ExaminationUnconfirmRequest(
        @Schema(description = "확정을 푸는 까닭. 환자 이름 같은 개인정보는 적지 않는다")
        @NotBlank(message = "확정을 푸는 까닭을 입력해 주세요.")
        @Size(max = 200, message = "까닭은 200자까지 입력할 수 있습니다.") String reason
) {
}
