package com.sleekydz86.emrclinical.prescription.dto;

import lombok.Getter;

import java.util.List;

@Getter
public class SafetyCheckResult {

    private final SafetyCheckStatus status;
    private final List<String> notices;

    private SafetyCheckResult(SafetyCheckStatus status, List<String> notices) {
        this.status = status;
        this.notices = notices;
    }

    public static SafetyCheckResult checked(List<String> notices) {
        return new SafetyCheckResult(SafetyCheckStatus.CHECKED, List.copyOf(notices));
    }

    public static SafetyCheckResult unavailable() {
        return new SafetyCheckResult(SafetyCheckStatus.UNAVAILABLE, List.of());
    }

    public static SafetyCheckResult skipped() {
        return new SafetyCheckResult(SafetyCheckStatus.SKIPPED, List.of());
    }
}
