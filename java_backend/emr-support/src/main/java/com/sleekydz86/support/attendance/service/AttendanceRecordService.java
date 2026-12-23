package com.sleekydz86.support.attendance.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.dto.InstitutionResponse;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.dto.AttendanceRecordPageResponse;
import com.sleekydz86.support.attendance.dto.AttendanceRecordResponse;
import com.sleekydz86.support.attendance.dto.InstitutionAttendanceResponse;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.type.AttendanceType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendanceRecordService {

    private static final int MAX_PAGE_SIZE = 100;

    private final AttendanceRepository attendanceRepository;
    private final UserRepository userRepository;
    private final InstitutionService institutionService;
    private final StaffStatusService staffStatusService;
    private final OperationPermissionGate permissions;

    public AttendanceRecordPageResponse search(Long actorId, Long userId, AttendanceType type,
            LocalDate from, LocalDate to, int page, int size) {
        String institution = TenantContext.requireTenantId();
        if (to.isBefore(from) || to.isAfter(from.plusYears(1))) {
            throw new BusinessException("조회 기간은 시작일부터 1년 안이어야 합니다.");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException("한 번에 1건부터 100건까지 조회할 수 있습니다.");
        }
        boolean manager = managesAttendance(actorId);
        if (!manager && userId != null && !userId.equals(actorId)) {
            throw new ForbiddenException("본인의 근태 기록만 조회할 수 있습니다.");
        }
        Page<AttendanceEntity> found = attendanceRepository.searchRecords(institution, manager ? userId : actorId, type,
                from.atStartOfDay(), to.plusDays(1).atStartOfDay(), PageRequest.of(page, size));
        return new AttendanceRecordPageResponse(manager, found.getTotalElements(),
                found.getContent().stream().map(AttendanceRecordResponse::from).toList());
    }

    public List<InstitutionAttendanceResponse> summarizeInstitutions() {
        if (!TenantContext.isAdmin()) {
            throw new ForbiddenException("전체 병원 근태 현황은 시스템 관리자만 조회할 수 있습니다.");
        }
        return institutionService.findAllActive().stream().map(this::summarize).toList();
    }

    private boolean managesAttendance(Long actorId) {
        if (TenantContext.isAdmin()) {
            return actorId != null;
        }
        return actorId != null
                && userRepository.findById(actorId).filter(user -> user.getRole() == RoleType.STAFF).isPresent()
                && permissions.isAllowed(actorId, OperationPermission.STAFF_MANAGE);
    }

    private InstitutionAttendanceResponse summarize(InstitutionResponse institution) {
        List<StaffStatusResponse> statuses = staffStatusService.getTodayStatusesOf(institution.getInstitutionCode(), null);
        return new InstitutionAttendanceResponse(institution.getInstitutionCode(), institution.getInstitutionName(), statuses.size(),
                count(statuses, StaffAvailability.WORKING, StaffAvailability.IN_TREATMENT),
                count(statuses, StaffAvailability.EDUCATION),
                count(statuses, StaffAvailability.FIELD_WORK),
                count(statuses, StaffAvailability.AWAY, StaffAvailability.MEAL),
                count(statuses, StaffAvailability.OFF_DUTY),
                count(statuses, StaffAvailability.NOT_STARTED),
                count(statuses, StaffAvailability.NEEDS_CHECK));
    }

    private long count(List<StaffStatusResponse> statuses, StaffAvailability... kinds) {
        List<String> names = Arrays.stream(kinds).map(Enum::name).toList();
        return statuses.stream().filter(status -> names.contains(status.status())).count();
    }
}
