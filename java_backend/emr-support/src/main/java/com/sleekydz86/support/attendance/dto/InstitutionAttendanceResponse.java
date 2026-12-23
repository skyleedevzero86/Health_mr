package com.sleekydz86.support.attendance.dto;

public record InstitutionAttendanceResponse(
        String institutionCode,
        String institutionName,
        long staffCount,
        long working,
        long education,
        long fieldWork,
        long away,
        long offDuty,
        long notStarted,
        long needsCheck
) {
}
