package com.sleekydz86.support.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.support.schedule.entity.WorkScheduleEntity;
import com.sleekydz86.support.schedule.type.ScheduleType;

import java.time.LocalDateTime;

public record ScheduleResponse(
        Long scheduleId,
        ScheduleType type,
        String title,
        String place,
        String memo,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime startAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime endAt
) {

    public static ScheduleResponse from(WorkScheduleEntity schedule) {
        return new ScheduleResponse(schedule.getScheduleId(), schedule.getType(), schedule.getTitle(), schedule.getPlace(),
                schedule.getMemo(), schedule.getStartAt(), schedule.getEndAt());
    }
}
