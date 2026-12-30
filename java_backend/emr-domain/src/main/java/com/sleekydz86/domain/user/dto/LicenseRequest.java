package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.type.LicenseKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

public record LicenseRequest(
        @Schema(description = "면허 종류")
        @NotNull(message = "면허 종류를 골라 주세요.")
        LicenseKind licenseKind,
        @Schema(description = "면허번호. 앞에 0 을 붙이지 않은 숫자 10자리까지", example = "12345")
        @NotNull(message = "면허번호를 입력해 주세요.")
        @Pattern(regexp = "^[1-9][0-9]{0,9}$", message = "면허번호는 0 으로 시작하지 않는 숫자 10자리까지 입력해 주세요.")
        String licenseNumber,
        @Schema(description = "면허 발급일. 몰라도 됨")
        @PastOrPresent(message = "면허 발급일은 오늘까지만 넣을 수 있습니다.")
        LocalDate issuedOn
) {
}
