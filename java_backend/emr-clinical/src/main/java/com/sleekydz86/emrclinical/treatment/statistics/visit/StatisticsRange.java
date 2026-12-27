package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentPeriod;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

public record StatisticsRange(StatisticsUnit unit, LocalDate start, LocalDate end, LocalDate lastDay) {

    public static final int OPEN_HOUR = 9;
    public static final int CLOSE_HOUR = 18;

    public static StatisticsRange of(StatisticsUnit unit, LocalDate start, LocalDate end, LocalDate today) {
        DocumentPeriod.requireOrder(start, end);
        String problem = switch (unit) {
            case DAILY -> start.equals(end) ? null : "일별은 하루만 고를 수 있습니다.";
            case PERIOD -> DocumentPeriod.isWithinMaxDays(start, end) ? null
                    : "기간별은 최대 " + DocumentPeriod.MAX_DAYS + "일까지 고를 수 있습니다.";
            case MONTHLY -> DocumentPeriod.isWholeMonth(start, end) ? null : "월별은 한 달 전체로만 조회할 수 있습니다.";
            case YEARLY -> start.getDayOfYear() == 1 && end.equals(start.plusYears(1).minusDays(1)) ? null
                    : "연도 전체는 1월 1일부터 12월 31일까지로만 조회할 수 있습니다.";
        };
        if (problem != null) {
            throw new ValidationException(problem);
        }
        if (start.isAfter(today)) {
            throw new ValidationException("아직 오지 않은 날은 조회할 수 없습니다.");
        }
        return new StatisticsRange(unit, start, end, end.isAfter(today) ? today : end);
    }

    public Map<Integer, String> buckets() {
        Map<Integer, String> buckets = new LinkedHashMap<>();
        switch (unit) {
            case DAILY -> {
                for (int hour = OPEN_HOUR; hour < CLOSE_HOUR; hour++) {
                    buckets.put(hour, String.format("%02d:00 ~ %02d:00", hour, hour + 1));
                }
            }
            case PERIOD, MONTHLY -> {
                for (int day = 0; day <= ChronoUnit.DAYS.between(start, lastDay); day++) {
                    LocalDate date = start.plusDays(day);
                    buckets.put(day, date.getMonthValue() + "월 " + date.getDayOfMonth() + "일");
                }
            }
            case YEARLY -> {
                for (int month = 1; month <= lastDay.getMonthValue(); month++) {
                    buckets.put(month, month + "월");
                }
            }
        }
        return buckets;
    }

    public String text() {
        return unit == StatisticsUnit.DAILY
                ? String.format("%s %02d:00 ~ %02d:00", start, OPEN_HOUR, CLOSE_HOUR)
                : start + " ~ " + end;
    }
}
