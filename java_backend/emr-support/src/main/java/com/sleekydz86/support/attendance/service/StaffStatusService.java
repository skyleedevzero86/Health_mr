package com.sleekydz86.support.attendance.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StaffStatusService {

    private final UserRepository userRepository;
    private final AttendanceRepository attendanceRepository;
    private final TreatmentRepository treatmentRepository;

    public List<StaffStatusResponse> getTodayStatuses(Long requesterId) {
        return getTodayStatusesOf(TenantContext.requireTenantId(), requesterId);
    }

    public List<StaffStatusResponse> getTodayStatusesOf(String institution, Long requesterId) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();

        Map<Long, AttendanceEntity> lastByUser = new HashMap<>();
        for (AttendanceEntity attendance : attendanceRepository.findByInstitutionAndPeriod(
                institution, today.atStartOfDay(), today.plusDays(1).atStartOfDay())) {
            lastByUser.put(attendance.getUserEntity().getId(), attendance);
        }

        Set<Long> inTreatment = new HashSet<>(treatmentRepository.findInProgressDoctorIds(
                institution, today.atStartOfDay(), today.plusDays(1).atStartOfDay()));

        return userRepository.findActiveByInstitution(institution).stream()
                .map(user -> toResponse(user, lastByUser.get(user.getId()), now, requesterId, inTreatment.contains(user.getId())))
                .toList();
    }

    public StaffStatusResponse getMyStatus(Long userId) {
        return getTodayStatuses(userId).stream()
                .filter(status -> status.userId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
    }

    private StaffStatusResponse toResponse(UserEntity user, AttendanceEntity last, LocalDateTime now, Long requesterId,
            boolean inTreatment) {
        StaffAvailability availability = StaffAvailability.from(last, now);
        if (inTreatment && availability != StaffAvailability.OFF_DUTY) {
            availability = StaffAvailability.IN_TREATMENT;
        }
        boolean self = requesterId != null && requesterId.equals(user.getId());
        String detail = self && last != null ? joinDetail(last) : null;
        LocalDateTime since = last != null ? last.getAttendanceTime().getValue() : null;
        String department = user.getDepartment() != null ? user.getDepartment().getName() : null;
        return new StaffStatusResponse(user.getId(), user.getName(), user.getRole().name(), department,
                availability.name(), availability.label(), availability.available(), since, detail);
    }

    private String joinDetail(AttendanceEntity attendance) {
        String location = attendance.getLocation();
        String remarks = attendance.getRemarks();
        if (location == null && remarks == null) {
            return null;
        }
        if (location == null) {
            return remarks;
        }
        return remarks == null ? location : location + " " + remarks;
    }
}
