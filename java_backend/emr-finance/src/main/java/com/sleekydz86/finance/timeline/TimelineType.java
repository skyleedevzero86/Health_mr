package com.sleekydz86.finance.timeline;

public enum TimelineType {
    CHECKIN("접수"),
    RESERVATION("예약"),
    TREATMENT("진료"),
    PRESCRIPTION("처방"),
    PAYMENT("수납"),
    CERTIFICATE("증명서");

    private final String label;

    TimelineType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
