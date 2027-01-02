package com.sleekydz86.finance.payment.dto;

import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CoverageConfirmRequest(
        @NotBlank(message = "확인한 사유를 적어 주세요.")
        @Size(max = 200, message = "사유는 200자까지 적을 수 있습니다.") String reason,
        @NotEmpty(message = "급여 구분을 확인할 진료비를 정해 주세요.") List<@NotNull @Valid FeeCoverage> items) {

    public record FeeCoverage(
            @NotNull(message = "진료비 번호는 필수입니다.") Long medicalFeeId,
            @NotNull(message = "급여 구분은 필수입니다.") CoverageKind coverageKind) {
    }
}
