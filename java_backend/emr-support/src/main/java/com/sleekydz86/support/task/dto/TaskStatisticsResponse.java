package com.sleekydz86.support.task.dto;

import java.time.LocalDate;
import java.util.List;

public record TaskStatisticsResponse(LocalDate from, LocalDate to, long created, long completed, long openOfCreated,
                                     List<Count> byStatus, List<Count> byType, List<AssigneeCount> byAssignee,
                                     List<DailyCount> daily) {

    public record Count(String key, long count) {
    }

    public record AssigneeCount(Long userId, String name, long assigned, long completed) {
    }

    public record DailyCount(LocalDate date, long created, long completed) {
    }
}
