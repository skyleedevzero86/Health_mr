package com.sleekydz86.support.attendance.service;

import com.sleekydz86.support.attendance.entity.AttendanceEntity;

import java.time.LocalDateTime;

public enum StaffAvailability {
    NOT_STARTED("출근 전", false),
    IN_TREATMENT("진료 중", false),
    WORKING("근무 중", true),
    AWAY("자리 비움", false),
    MEAL("식사 중", false),
    EDUCATION("교육 중", false),
    FIELD_WORK("외근", false),
    OFF_DUTY("퇴근", false);

    private final String label;
    private final boolean available;

    StaffAvailability(String label, boolean available) {
        this.label = label;
        this.available = available;
    }

    public String label() {
        return label;
    }

    public boolean available() {
        return available;
    }

    public static StaffAvailability from(AttendanceEntity last, LocalDateTime now) {
        if (last == null) {
            return NOT_STARTED;
        }
        boolean ended = last.getEndTime() != null && !last.getEndTime().isAfter(now);
        return switch (last.getAttendanceType()) {
            case CHECK_IN -> WORKING;
            case CHECK_OUT -> OFF_DUTY;
            case AWAY -> ended ? WORKING : AWAY;
            case MEAL -> ended ? WORKING : MEAL;
            case EDUCATION -> ended ? WORKING : EDUCATION;
            case FIELD_WORK -> ended ? WORKING : FIELD_WORK;
        };
    }
}
