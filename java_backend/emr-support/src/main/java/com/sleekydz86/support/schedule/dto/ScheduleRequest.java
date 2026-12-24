package com.sleekydz86.support.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.support.schedule.type.ScheduleType;

import java.time.LocalDateTime;

public record ScheduleRequest(
        ScheduleType type,
        String title,
        String place,
        String memo,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime startAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime endAt
) {
}
