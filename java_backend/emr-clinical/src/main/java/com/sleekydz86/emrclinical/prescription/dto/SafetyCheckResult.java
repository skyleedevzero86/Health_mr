package com.sleekydz86.emrclinical.prescription.dto;

import lombok.Getter;

import java.util.List;

@Getter
public class SafetyCheckResult {

    private final SafetyCheckStatus status;
    private final List<String> notices;
    private final ContraindicationCheckResult contraindication;

    private SafetyCheckResult(SafetyCheckStatus status, List<String> notices,
            ContraindicationCheckResult contraindication) {
        this.status = status;
        this.notices = notices;
        this.contraindication = contraindication;
    }

    public static SafetyCheckResult checked(List<String> notices) {
        return new SafetyCheckResult(SafetyCheckStatus.CHECKED, List.copyOf(notices),
                ContraindicationCheckResult.skipped());
    }

    public static SafetyCheckResult unavailable() {
        return new SafetyCheckResult(SafetyCheckStatus.UNAVAILABLE, List.of(),
                ContraindicationCheckResult.skipped());
    }

    public static SafetyCheckResult skipped() {
        return new SafetyCheckResult(SafetyCheckStatus.SKIPPED, List.of(),
                ContraindicationCheckResult.skipped());
    }

    public SafetyCheckResult withContraindication(ContraindicationCheckResult contraindication) {
        return new SafetyCheckResult(status, notices, contraindication);
    }
}
