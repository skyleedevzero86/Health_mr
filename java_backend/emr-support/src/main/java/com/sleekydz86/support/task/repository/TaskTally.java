package com.sleekydz86.support.task.repository;

import java.time.LocalDate;

public record TaskTally(LocalDate date, boolean completion, String taskType, String status, Long assigneeId, String assignee, long count) {
}
