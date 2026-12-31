package com.sleekydz86.care.visitconfirmation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record VisitConfirmationRequest(
        @Schema(description = "확인할 진료의 시작일")
        @NotNull(message = "시작일을 입력해 주세요.") LocalDate visitFrom,
        @Schema(description = "확인할 진료의 종료일")
        @NotNull(message = "종료일을 입력해 주세요.")
        @PastOrPresent(message = "종료일은 오늘보다 늦을 수 없습니다.") LocalDate visitTo,
        @Schema(description = "용도")
        @Size(max = 100, message = "용도는 100자까지 입력할 수 있습니다.") String purpose,
        @Schema(description = "고칠 때 읽은 수정 번호. 새로 쓸 때는 비운다") Integer revision
) {

    @Schema(description = "시작일이 종료일보다 늦지 않은지")
    @AssertTrue(message = "종료일은 시작일보다 빠를 수 없습니다.")
    public boolean isPeriodInOrder() {
        return visitFrom == null || visitTo == null || !visitTo.isBefore(visitFrom);
    }
}
