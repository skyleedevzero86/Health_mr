package com.sleekydz86.support.attendance.domain;

import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.type.AttendanceType;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public record WorkShift(AttendanceEntity last, AttendanceEntity checkIn) {

    private static final Duration WORK_WITH_BREAK = Duration.ofHours(9);
    private static final Duration LONGEST = Duration.ofHours(24);

    public static LocalDateTime standardEnd(LocalDateTime checkInTime) {
        return checkInTime.plus(WORK_WITH_BREAK);
    }

    public static LocalDateTime latestEnd(LocalDateTime checkInTime) {
        return checkInTime.plus(LONGEST);
    }

    public static long workedMinutes(List<AttendanceEntity> attendances, LocalDateTime until) {
        List<AttendanceEntity> ordered = attendances.stream()
                .sorted(Comparator.comparing((AttendanceEntity attendance) -> attendance.getAttendanceTime().getValue())
                        .thenComparing(AttendanceEntity::getAttendanceId))
                .toList();
        Map<List<Object>, LocalDateTime> started = new HashMap<>();
        long minutes = 0;
        for (AttendanceEntity attendance : ordered) {
            List<Object> owner = Arrays.asList(attendance.getUserEntity().getId(), attendance.getInttCd());
            LocalDateTime time = attendance.getAttendanceTime().getValue();
            if (attendance.getAttendanceType() == AttendanceType.CHECK_IN) {
                started.remove(owner);
                if (!time.isAfter(until)) {
                    started.put(owner, time);
                }
            } else if (attendance.getAttendanceType() == AttendanceType.CHECK_OUT) {
                LocalDateTime start = started.remove(owner);
                minutes += start == null ? 0 : Duration.between(start, time).toMinutes();
            }
        }
        return minutes;
    }

    public boolean offDuty() {
        return last == null || last.getAttendanceType() == AttendanceType.CHECK_OUT;
    }

    public boolean outOfOfficeAt(LocalDateTime at) {
        return last != null
                && (last.getAttendanceType() == AttendanceType.EDUCATION || last.getAttendanceType() == AttendanceType.FIELD_WORK)
                && (last.getEndTime() == null || last.getEndTime().isAfter(at));
    }

    public boolean confirmedAt(LocalDateTime at) {
        if (offDuty() || checkIn == null) {
            return false;
        }
        LocalDateTime plannedEnd = checkIn.getEndTime();
        return !at.isAfter(plannedEnd != null ? plannedEnd : standardEnd(checkIn.getAttendanceTime().getValue()));
    }
}
