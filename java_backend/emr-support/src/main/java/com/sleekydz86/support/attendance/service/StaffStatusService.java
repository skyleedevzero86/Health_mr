package com.sleekydz86.support.attendance.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.type.AttendanceType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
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
        return statusesOf(institution, requesterId, now, treatmentsOf(institution, now));
    }

    public List<StaffStatusResponse> getAttendanceStatuses(Long requesterId) {
        return statusesOf(TenantContext.requireTenantId(), requesterId, LocalDateTime.now(), Map.of());
    }

    private List<StaffStatusResponse> statusesOf(String institution, Long requesterId, LocalDateTime now,
            Map<Long, LocalDateTime> treatmentByDoctor) {
        Map<Long, AttendanceEntity> lastByUser = byUser(attendanceRepository.findLatestByInstitution(institution, null));
        Map<Long, AttendanceEntity> checkInByUser = byUser(
                attendanceRepository.findLatestByInstitution(institution, AttendanceType.CHECK_IN));

        return userRepository.findActiveByInstitution(institution).stream()
                .map(user -> toResponse(user, new WorkShift(lastByUser.get(user.getId()), checkInByUser.get(user.getId())),
                        now, requesterId, treatmentByDoctor.get(user.getId())))
                .toList();
    }

    private static Map<Long, AttendanceEntity> byUser(List<AttendanceEntity> attendances) {
        Map<Long, AttendanceEntity> result = new HashMap<>();
        attendances.forEach(attendance -> result.put(attendance.getUserEntity().getId(), attendance));
        return result;
    }

    private static boolean inTreatment(WorkShift shift, LocalDateTime now, LocalDateTime treatmentDate) {
        if (treatmentDate == null || !shift.confirmedAt(now)) {
            return false;
        }
        LocalDate since = shift.checkIn().getAttendanceTime().getValue().toLocalDate();
        return !treatmentDate.isBefore(since.atStartOfDay());
    }

    public StaffStatusResponse getMyStatus(Long userId) {
        String institution = TenantContext.requireTenantId();
        LocalDateTime now = LocalDateTime.now();
        UserEntity me = userRepository.findActiveByInstitution(institution).stream()
                .filter(user -> user.getId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        WorkShift shift = new WorkShift(latest(userId, institution, null), latest(userId, institution, AttendanceType.CHECK_IN));
        return toResponse(me, shift, now, userId, treatmentsOf(institution, now).get(userId));
    }

    private AttendanceEntity latest(Long userId, String institution, AttendanceType type) {
        return attendanceRepository.findLatestFirst(userId, institution, type, PageRequest.of(0, 1)).stream()
                .findFirst().orElse(null);
    }

    private Map<Long, LocalDateTime> treatmentsOf(String institution, LocalDateTime now) {
        Map<Long, LocalDateTime> treatmentByDoctor = new HashMap<>();
        for (TreatmentRepository.InProgressDoctor doctor : treatmentRepository.findInProgressDoctors(
                institution, now.toLocalDate().plusDays(1).atStartOfDay())) {
            treatmentByDoctor.put(doctor.getDoctorId(), doctor.getLatestDate());
        }
        return treatmentByDoctor;
    }

    private StaffStatusResponse toResponse(UserEntity user, WorkShift shift, LocalDateTime now, Long requesterId,
            LocalDateTime treatmentDate) {
        AttendanceEntity last = shift.last();
        StaffAvailability availability = StaffAvailability.from(shift, now);
        if (inTreatment(shift, now, treatmentDate)) {
            availability = StaffAvailability.IN_TREATMENT;
        }
        boolean self = requesterId != null && requesterId.equals(user.getId());
        String detail = self && last != null ? joinDetail(last) : null;
        LocalDateTime since = self && last != null ? last.getAttendanceTime().getValue() : null;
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
