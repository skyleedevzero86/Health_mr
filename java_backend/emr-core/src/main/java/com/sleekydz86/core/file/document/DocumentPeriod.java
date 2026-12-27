package com.sleekydz86.core.file.document;

import com.sleekydz86.core.common.exception.custom.ValidationException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public record DocumentPeriod(String name, LocalDate start, LocalDate end) {

    public static final int MAX_DAYS = 7;

    public static DocumentPeriod of(LocalDate start, LocalDate end) {
        requireOrder(start, end);
        if (start.equals(end)) {
            return new DocumentPeriod("일별", start, end);
        }
        if (isWithinMaxDays(start, end)) {
            return new DocumentPeriod("기간별", start, end);
        }
        if (isWholeMonth(start, end)) {
            return new DocumentPeriod("월별", start, end);
        }
        throw new ValidationException("하루나 최대 " + MAX_DAYS + "일이나 한 달 전체로만 문서를 만들 수 있습니다.");
    }

    public String fileName(String title) {
        return name + "_" + title.replace(" ", "") + "_" + start + "_" + end;
    }

    public static void requireOrder(LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) {
            throw new ValidationException("시작일과 종료일을 올바르게 입력해 주세요.");
        }
    }

    public static boolean isWithinMaxDays(LocalDate start, LocalDate end) {
        return ChronoUnit.DAYS.between(start, end) < MAX_DAYS;
    }

    public static boolean isWholeMonth(LocalDate start, LocalDate end) {
        return start.getDayOfMonth() == 1 && end.equals(start.plusMonths(1).minusDays(1));
    }
}
