package com.sleekydz86.support.attendance.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.support.attendance.type.LeaveAction;

import java.time.LocalDateTime;

public record LeaveHistoryResponse(LeaveAction action, String actorName, String reason,
                                   @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime occurredAt) {
}
