package com.sleekydz86.support.attendance.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.type.AttendanceType;

import java.time.LocalDateTime;

public record AttendanceRecordResponse(
        Long attendanceId,
        Long userId,
        String userName,
        String role,
        String departmentName,
        AttendanceType attendanceType,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime attendanceTime,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime endTime,
        String location,
        String remarks
) {

    public static AttendanceRecordResponse from(AttendanceEntity entity) {
        UserEntity user = entity.getUserEntity();
        return new AttendanceRecordResponse(entity.getAttendanceId(), user.getId(), user.getName(), user.getRole().name(),
                user.getDepartment() == null ? null : user.getDepartment().getName(), entity.getAttendanceType(),
                entity.getAttendanceTime().getValue(), entity.getEndTime(), entity.getLocation(), entity.getRemarks());
    }
}
