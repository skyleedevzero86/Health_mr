package com.sleekydz86.support.attendance.dto;

import java.util.List;

public record AttendanceRecordPageResponse(boolean manager, long totalCount, List<AttendanceRecordResponse> records) {
}
