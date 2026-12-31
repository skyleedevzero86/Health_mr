package com.sleekydz86.finance.medicalfee.entity;

public enum CoverageKind {
    COVERED("급여"),
    FULL_SELF_PAY("전액본인부담"),
    NON_COVERED("비급여");

    private final String title;

    CoverageKind(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
