package com.sleekydz86.support.attendance.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record StaffStatusResponse(
        Long userId,
        String name,
        String role,
        String departmentName,
        String status,
        String statusLabel,
        boolean available,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime since,
        String detail
) {
}
