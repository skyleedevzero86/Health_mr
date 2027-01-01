package com.sleekydz86.core.common.time;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public final class DayEnd {

    private static final LocalTime LAST_MICROSECOND = LocalTime.of(23, 59, 59, 999_999_000);

    private DayEnd() {
    }

    public static LocalDateTime of(LocalDate date) {
        return date.atTime(LAST_MICROSECOND);
    }
}
