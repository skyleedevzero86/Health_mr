package com.sleekydz86.support.attendance.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.dto.AttendanceStatisticsResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.entity.LeaveEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.repository.LeaveRepository;
import com.sleekydz86.support.attendance.type.AttendanceType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendanceStatisticsService {

    private final AttendanceRepository attendanceRepository;
    private final LeaveRepository leaveRepository;
    private final UserRepository userRepository;
    private final OperationPermissionGate permissions;

    public AttendanceStatisticsResponse getDailyStatistics(Long actorId, LocalDate date) {
        permissions.require(actorId, OperationPermission.STATISTICS_VIEW);
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = DayEnd.of(date);

        List<AttendanceEntity> attendances = attendanceRepository
                .findByAttendanceTime_ValueBetweenAndInttCd(start, WorkShift.latestEnd(end), TenantContext.requireTenantId());

        return buildStatisticsResponse(attendances, end, date, null, null, null);
    }

    public AttendanceStatisticsResponse getWeeklyStatistics(Long actorId, LocalDate startDate, LocalDate endDate) {
        permissions.require(actorId, OperationPermission.STATISTICS_VIEW);
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = DayEnd.of(endDate);

        List<AttendanceEntity> attendances = attendanceRepository
                .findByAttendanceTime_ValueBetweenAndInttCd(start, WorkShift.latestEnd(end), TenantContext.requireTenantId());

        return buildStatisticsResponse(attendances, end, null, startDate, endDate, null);
    }

    public AttendanceStatisticsResponse getMonthlyStatistics(Long actorId, int year, int month) {
        permissions.require(actorId, OperationPermission.STATISTICS_VIEW);
        LocalDate startDate = LocalDate.of(year, month, 1);
        LocalDate endDate = startDate.withDayOfMonth(startDate.lengthOfMonth());
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = DayEnd.of(endDate);

        List<AttendanceEntity> attendances = attendanceRepository
                .findByAttendanceTime_ValueBetweenAndInttCd(start, WorkShift.latestEnd(end), TenantContext.requireTenantId());

        return buildStatisticsResponse(attendances, end, null, startDate, endDate, null);
    }

    public AttendanceStatisticsResponse getUserStatistics(Long userId, LocalDate startDate, LocalDate endDate) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("사용자를 찾을 수 없습니다."));

        LocalDateTime start = startDate != null ? startDate.atStartOfDay() : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = endDate != null ? DayEnd.of(endDate) : LocalDateTime.now();

        List<AttendanceEntity> attendances = attendanceRepository
                .findByUserEntity_IdAndAttendanceTime_ValueBetween(userId, start, WorkShift.latestEnd(end));

        return buildStatisticsResponse(attendances, end, null,
                startDate != null ? startDate : start.toLocalDate(),
                endDate != null ? endDate : end.toLocalDate(),
                userId);
    }

    public AttendanceStatisticsResponse getAdminStatistics(Long actorId, LocalDate startDate, LocalDate endDate) {
        permissions.require(actorId, OperationPermission.STATISTICS_VIEW);

        LocalDateTime start = startDate != null ? startDate.atStartOfDay() : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = endDate != null ? DayEnd.of(endDate) : LocalDateTime.now();

        List<AttendanceEntity> attendances = attendanceRepository
                .findByAttendanceTime_ValueBetweenAndInttCd(start, WorkShift.latestEnd(end), TenantContext.requireTenantId());

        return buildStatisticsResponse(attendances, end, null,
                startDate != null ? startDate : start.toLocalDate(),
                endDate != null ? endDate : end.toLocalDate(),
                null);
    }

    private AttendanceStatisticsResponse buildStatisticsResponse(
            List<AttendanceEntity> withNextDay, LocalDateTime end, LocalDate date,
            LocalDate startDate, LocalDate endDate, Long userId) {

        List<AttendanceEntity> attendances = withNextDay.stream()
                .filter(attendance -> !attendance.getAttendanceTime().getValue().isAfter(end))
                .toList();
        long totalAttendances = attendances.size();
        long totalCheckIns = attendances.stream()
                .filter(a -> a.getAttendanceType() == AttendanceType.CHECK_IN)
                .count();
        long totalCheckOuts = attendances.stream()
                .filter(a -> a.getAttendanceType() == AttendanceType.CHECK_OUT)
                .count();

        List<AttendanceEntity> checkIns = attendances.stream()
                .filter(a -> a.getAttendanceType() == AttendanceType.CHECK_IN)
                .collect(Collectors.toList());

        List<AttendanceEntity> checkOuts = attendances.stream()
                .filter(a -> a.getAttendanceType() == AttendanceType.CHECK_OUT)
                .collect(Collectors.toList());

        long totalWorkingMinutes = WorkShift.workedMinutes(withNextDay, end);

        Map<AttendanceType, Long> typeStats = attendances.stream()
                .collect(Collectors.groupingBy(AttendanceEntity::getAttendanceType, Collectors.counting()));

        LocalTime avgCheckInTime = null;
        if (!checkIns.isEmpty()) {
            long totalSeconds = checkIns.stream()
                    .mapToLong(a -> a.getAttendanceTime().getValue().toLocalTime().toSecondOfDay())
                    .sum();
            avgCheckInTime = LocalTime.ofSecondOfDay(totalSeconds / checkIns.size());
        }

        LocalTime avgCheckOutTime = null;
        if (!checkOuts.isEmpty()) {
            long totalSeconds = checkOuts.stream()
                    .mapToLong(a -> a.getAttendanceTime().getValue().toLocalTime().toSecondOfDay())
                    .sum();
            avgCheckOutTime = LocalTime.ofSecondOfDay(totalSeconds / checkOuts.size());
        }

        long avgWorkingMinutes = totalCheckIns > 0 ? totalWorkingMinutes / totalCheckIns : 0;

        LocalDate leaveStartDate = startDate != null ? startDate : (date != null ? date : LocalDate.now().minusMonths(1));
        LocalDate leaveEndDate = endDate != null ? endDate : (date != null ? date : LocalDate.now());

        List<LeaveEntity> leaves;
        if (userId != null) {
            leaves = leaveRepository.findByUserEntity_IdAndStartDateBetween(userId, leaveStartDate, leaveEndDate);
        } else {
            leaves = leaveRepository.findByInttCdAndStartDateBetween(
                    TenantContext.requireTenantId(), leaveStartDate, leaveEndDate);
        }

        long totalLeaves = leaves.size();
        long approvedLeaves = leaves.stream().filter(l -> "APPROVED".equals(l.getStatus())).count();
        long pendingLeaves = leaves.stream().filter(l -> "PENDING".equals(l.getStatus())).count();
        long rejectedLeaves = leaves.stream().filter(l -> "REJECTED".equals(l.getStatus())).count();

        String userName = null;
        if (userId != null) {
            UserEntity user = userRepository.findById(userId).orElse(null);
            userName = user != null ? user.getName() : null;
        }

        return AttendanceStatisticsResponse.builder()
                .date(date)
                .startDate(startDate)
                .endDate(endDate)
                .userId(userId)
                .userName(userName)
                .totalAttendances(totalAttendances)
                .totalCheckIns(totalCheckIns)
                .totalCheckOuts(totalCheckOuts)
                .totalWorkingMinutes(totalWorkingMinutes)
                .attendanceTypeStatistics(typeStats)
                .averageCheckInTime(avgCheckInTime)
                .averageCheckOutTime(avgCheckOutTime)
                .averageWorkingMinutes(avgWorkingMinutes)
                .totalLeaves(totalLeaves)
                .approvedLeaves(approvedLeaves)
                .pendingLeaves(pendingLeaves)
                .rejectedLeaves(rejectedLeaves)
                .build();
    }
}

