package com.sleekydz86.emrclinical.prescription.dto;

import lombok.Getter;

import java.util.List;

@Getter
public class AdministrativeActionCheckResult {

    private final SafetyCheckStatus status;
    private final List<String> notices;
    private final List<String> unverifiedDrugCodes;

    private AdministrativeActionCheckResult(SafetyCheckStatus status, List<String> notices, List<String> unverifiedDrugCodes) {
        this.status = status;
        this.notices = notices;
        this.unverifiedDrugCodes = unverifiedDrugCodes;
    }

    public static AdministrativeActionCheckResult of(List<String> notices, List<String> unverifiedDrugCodes) {
        return new AdministrativeActionCheckResult(unverifiedDrugCodes.isEmpty() ? SafetyCheckStatus.CHECKED : SafetyCheckStatus.UNAVAILABLE,
                List.copyOf(notices), List.copyOf(unverifiedDrugCodes));
    }

    public static AdministrativeActionCheckResult skipped() {
        return new AdministrativeActionCheckResult(SafetyCheckStatus.SKIPPED, List.of(), List.of());
    }
}
