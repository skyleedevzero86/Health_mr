package com.sleekydz86.domain.notification.type;

public enum UnhandledReason {
    NO_RECIPIENT("받을 직원 없음"),
    SEND_FAILED("보내기 실패");

    private final String label;

    UnhandledReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
