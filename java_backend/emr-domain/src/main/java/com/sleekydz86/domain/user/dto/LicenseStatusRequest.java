package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.type.LicenseStatus;
import jakarta.validation.constraints.NotNull;

public record LicenseStatusRequest(
        @NotNull(message = "면허 상태를 골라 주세요.")
        LicenseStatus licenseStatus
) {
}
