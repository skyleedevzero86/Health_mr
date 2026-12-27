package com.sleekydz86.support.statistics.category;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;

import java.util.Arrays;
import java.util.List;

public enum StatisticsCategory {
    DEPARTMENT("진료과별 접수", "접수한 때를 기준으로 셉니다. 취소한 접수도 넣습니다.", List.of()),
    TREATMENT_TYPE("진료 유형별", "진료를 등록한 때를 기준으로 셉니다. 취소한 진료는 뺍니다.", List.of(
            new Type(TreatmentType.OUTPATIENT, "외래", "257de0"),
            new Type(TreatmentType.INPATIENT, "입원", "f47230"),
            new Type(TreatmentType.EMERGENCY, "응급", "00b894"))),
    RESERVATION("예약 상태별", "예약한 날짜와 시각을 기준으로 오늘까지 셉니다.", List.of(
            new Type(ReservationStatus.PENDING, "대기 중", "f2a600"),
            new Type(ReservationStatus.CONFIRMED, "확인됨", "ee7fac"),
            new Type(ReservationStatus.COMPLETED, "완료", "257de0"),
            new Type(ReservationStatus.CANCELLED, "취소", "00b894"))),
    EXAMINATION("검사 종류별", "검사 결과를 등록한 때를 기준으로 셉니다. 취소한 결과는 뺍니다.", List.of()),
    PRESCRIPTION("처방 상태별", "처방한 때를 기준으로 셉니다.", List.of(
            new Type(PrescriptionStatus.PENDING, "대기", "f2a600"),
            new Type(PrescriptionStatus.PRESCRIBED, "처방 완료", "ee7fac"),
            new Type(PrescriptionStatus.DISPENSED, "조제 완료", "257de0"),
            new Type(PrescriptionStatus.CANCELLED, "취소", "00b894")));

    record Type(Enum<?> code, String name, String color) {
    }

    private final String label;
    private final String basis;
    private final List<Type> types;

    StatisticsCategory(String label, String basis, List<Type> types) {
        this.label = label;
        this.basis = basis;
        this.types = types;
    }

    public static StatisticsCategory of(String value) {
        return Arrays.stream(values())
                .filter(category -> category.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new ValidationException(
                        "통계 종류는 DEPARTMENT, TREATMENT_TYPE, RESERVATION, EXAMINATION, PRESCRIPTION 가운데 하나로 골라 주세요."));
    }

    public String label() {
        return label;
    }

    String basis() {
        return basis;
    }

    List<Type> types() {
        return types;
    }
}
