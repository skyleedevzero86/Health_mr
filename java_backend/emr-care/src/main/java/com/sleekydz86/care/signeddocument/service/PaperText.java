package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.domain.patient.entity.PatientEntity;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

final class PaperText {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy년 MM월 dd일");
    private static final DateTimeFormatter RRN_FRONT = DateTimeFormatter.ofPattern("yyMMdd");

    private PaperText() {
    }

    static String day(LocalDate date) {
        return date == null ? "" : date.format(DAY);
    }

    static String period(LocalDate from, LocalDate to) {
        return from == null && to == null ? "" : day(from) + " ~ " + day(to);
    }

    static String rrnFront(PatientEntity patient) {
        return patient.getPatientBirth() == null ? "" : patient.getPatientBirth().format(RRN_FRONT) + "-*******";
    }

    static String gender(PatientEntity patient) {
        return switch (String.valueOf(patient.getPatientGender())) {
            case "M" -> "남성";
            case "F" -> "여성";
            default -> "";
        };
    }

    static String check(boolean checked) {
        return checked ? "■" : "□";
    }
}
