package com.sleekydz86.emrclinical.prescription.dto;

import lombok.Getter;

import java.util.List;

@Getter
public class ContraindicationCheckResult {

    private final SafetyCheckStatus status;
    private final List<ContraindicationNotice> notices;
    private final List<String> unverifiedDrugCodes;

    private ContraindicationCheckResult(SafetyCheckStatus status, List<ContraindicationNotice> notices,
            List<String> unverifiedDrugCodes) {
        this.status = status;
        this.notices = notices;
        this.unverifiedDrugCodes = unverifiedDrugCodes;
    }

    public static ContraindicationCheckResult checked(List<ContraindicationNotice> notices,
            List<String> unverifiedDrugCodes) {
        return new ContraindicationCheckResult(SafetyCheckStatus.CHECKED, List.copyOf(notices),
                List.copyOf(unverifiedDrugCodes));
    }

    public static ContraindicationCheckResult unavailable(List<String> unverifiedDrugCodes) {
        return new ContraindicationCheckResult(SafetyCheckStatus.UNAVAILABLE, List.of(),
                List.copyOf(unverifiedDrugCodes));
    }

    public static ContraindicationCheckResult skipped() {
        return new ContraindicationCheckResult(SafetyCheckStatus.SKIPPED, List.of(), List.of());
    }
}
