package com.sleekydz86.domain.notification.type;

public enum NotificationType {
    RESERVATION_CANCELLED("예약 취소"),
    RESERVATION_CHANGED("예약 변경"),
    TREATMENT_CALLED("진료실 호출"),
    PAYMENT_RECOVERY_FAILED("결제 복구 실패"),
    TASK_ASSIGNED("업무 배정"),
    TASK_HANDOVER("업무 인수인계"),
    TASK_COMPLETED("업무 완료"),
    CHECKIN_REGISTERED("신규 접수"),
    CHECKIN_WAITING("배정 대기");

    private final String label;

    NotificationType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
