package com.sleekydz86.support.attendance.service;

import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.type.AttendanceType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
public class ShiftFinder {

    private final AttendanceRepository attendanceRepository;
    private final InstitutionService institutionService;

    public WorkShift find(Long userId, String institution) {
        return new WorkShift(latest(userId, institution, null), latest(userId, institution, AttendanceType.CHECK_IN));
    }

    public boolean unfinishedElsewhere(Long userId, String institution) {
        return elsewhere(userId, institution).anyMatch(shift -> !shift.offDuty());
    }

    public boolean workingElsewhere(Long userId, String institution, LocalDateTime at) {
        return elsewhere(userId, institution).anyMatch(shift -> shift.confirmedAt(at));
    }

    private Stream<WorkShift> elsewhere(Long userId, String institution) {
        return institutionService.findActiveCodesOf(userId).stream()
                .filter(other -> !other.equals(institution))
                .map(other -> find(userId, other));
    }

    private AttendanceEntity latest(Long userId, String institution, AttendanceType type) {
        return attendanceRepository.findLatestFirst(userId, institution, type, PageRequest.of(0, 1)).stream()
                .findFirst().orElse(null);
    }
}
