package com.sleekydz86.support.attendance.service;

import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.service.AvailableDoctorSource;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.recess.repository.RecessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AvailableDoctorFinder implements AvailableDoctorSource {

    private final StaffStatusService staffStatusService;
    private final UserRepository userRepository;
    private final RecessRepository recessRepository;
    private final ShiftFinder shiftFinder;

    @Override
    public List<Long> availableDoctorIds(String institution, Long departmentId) {
        Set<Long> available = staffStatusService.getTodayStatusesOf(institution, null).stream()
                .filter(StaffStatusResponse::available)
                .map(StaffStatusResponse::userId)
                .collect(Collectors.toSet());
        recessRepository.findUserIdsInRecess(institution, LocalDateTime.now()).forEach(available::remove);
        return userRepository.findActiveByInstitution(institution).stream()
                .filter(user -> user.getRole() == RoleType.DOCTOR && available.contains(user.getId()))
                .filter(user -> user.getDepartment() != null && departmentId.equals(user.getDepartment().getId()))
                .filter(user -> !shiftFinder.workingElsewhere(user.getId(), institution, LocalDateTime.now()))
                .map(user -> user.getId())
                .toList();
    }

    @Override
    public boolean isOnDuty(String institution, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        WorkShift shift = shiftFinder.find(userId, institution);
        return shift.confirmedAt(now) && !shift.outOfOfficeAt(now)
                && !recessRepository.findUserIdsInRecess(institution, now).contains(userId)
                && !shiftFinder.workingElsewhere(userId, institution, now);
    }
}
