package com.sleekydz86.emrclinical.prescription.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;

import java.util.List;

@Getter
public class SafetyCheckResult {

    private final SafetyCheckStatus status;
    private final List<String> notices;
    private final ContraindicationCheckResult contraindication;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final AdministrativeActionCheckResult administrativeAction;

    private SafetyCheckResult(SafetyCheckStatus status, List<String> notices,
            ContraindicationCheckResult contraindication, AdministrativeActionCheckResult administrativeAction) {
        this.status = status;
        this.notices = notices;
        this.contraindication = contraindication;
        this.administrativeAction = administrativeAction;
    }

    public static SafetyCheckResult checked(List<String> notices) {
        return new SafetyCheckResult(SafetyCheckStatus.CHECKED, List.copyOf(notices),
                ContraindicationCheckResult.skipped(), null);
    }

    public static SafetyCheckResult unavailable() {
        return new SafetyCheckResult(SafetyCheckStatus.UNAVAILABLE, List.of(),
                ContraindicationCheckResult.skipped(), null);
    }

    public static SafetyCheckResult skipped() {
        return new SafetyCheckResult(SafetyCheckStatus.SKIPPED, List.of(),
                ContraindicationCheckResult.skipped(), null);
    }

    public SafetyCheckResult withContraindication(ContraindicationCheckResult contraindication) {
        return new SafetyCheckResult(status, notices, contraindication, administrativeAction);
    }

    public SafetyCheckResult withAdministrativeAction(AdministrativeActionCheckResult administrativeAction) {
        return new SafetyCheckResult(status, notices, contraindication, administrativeAction);
    }
}
