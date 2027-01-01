package com.sleekydz86.support.attendance.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.support.attendance.type.LeaveAction;
import com.sleekydz86.support.attendance.repository.LeaveHistoryRepository;
import com.sleekydz86.support.attendance.entity.LeaveHistoryEntity;
import com.sleekydz86.support.attendance.dto.LeaveHistoryResponse;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import java.util.Map;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.domain.service.AttendanceDomainService;
import com.sleekydz86.support.attendance.dto.AttendanceRegisterRequest;
import com.sleekydz86.support.attendance.dto.AttendanceResponse;
import com.sleekydz86.support.attendance.dto.LeaveRegisterRequest;
import com.sleekydz86.support.attendance.dto.LeaveResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.entity.LeaveEntity;
import com.sleekydz86.support.attendance.factory.AttendanceFactory;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.repository.LeaveRepository;
import com.sleekydz86.support.attendance.type.AttendanceType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendanceService implements BaseService<AttendanceEntity, Long> {

    private final AttendanceRepository attendanceRepository;
    private final LeaveRepository leaveRepository;
    private final DoctorLeaveFinder doctorLeaveFinder;
    private final LeaveHistoryRepository leaveHistoryRepository;
    private final UserRepository userRepository;
    private final ShiftFinder shiftFinder;
    private final AttendanceFactory attendanceFactory;
    private final AttendanceDomainService attendanceDomainService;
    private final EventPublisher eventPublisher;
    private final OperationPermissionGate permissions;
    private final AuditService auditService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceResponse registerAttendance(Long userId, AttendanceRegisterRequest request) {
        String institution = TenantContext.requireTenantId();
        UserEntity user = userRepository.findWithLockById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));

        if (request.getAttendanceType() == AttendanceType.TREATMENT
                && user.getRole() != RoleType.DOCTOR && user.getRole() != RoleType.NURSE) {
            throw new ForbiddenException("진료 근태는 의사와 간호사만 등록할 수 있습니다.");
        }

        attendanceDomainService.validateAttendanceTime(
                request.getAttendanceType(),
                request.getAttendanceTime(),
                request.getEndTime()
        );

        attendanceDomainService.requireRecordableTime(request.getAttendanceType(), request.getAttendanceTime(), LocalDateTime.now());
        WorkShift shift = shiftFinder.find(userId, institution);
        if (request.getAttendanceType() == AttendanceType.CHECK_IN && shiftFinder.unfinishedElsewhere(userId, institution)) {
            throw new BusinessException("다른 병원의 근무가 끝나지 않았습니다. 그 병원에서 퇴근을 등록한 뒤 출근해 주세요.");
        }
        attendanceDomainService.requireTransition(shift, request.getAttendanceType(), request.getAttendanceTime());
        if (request.getAttendanceType() != AttendanceType.CHECK_IN) {
            attendanceDomainService.closePrevious(shift.last(), request.getAttendanceTime());
        }

        LocalDateTime endTime = request.getAttendanceType() == AttendanceType.CHECK_IN
                ? WorkShift.standardEnd(request.getAttendanceTime())
                : request.getEndTime();
        AttendanceEntity attendance = attendanceFactory.create(
                user,
                request.getAttendanceType(),
                request.getAttendanceTime(),
                endTime,
                request.getLocation(),
                request.getRemarks()
        );

        AttendanceEntity saved = attendanceRepository.save(attendance);
        
        eventPublisher.publish(new com.sleekydz86.core.event.domain.AttendanceRegisteredEvent(
                saved.getAttendanceId(),
                saved.getUserEntity().getId(),
                saved.getUserEntity().getName(),
                saved.getAttendanceType().name(),
                saved.getAttendanceTime().getValue()
        ));

        return AttendanceResponse.from(saved);
    }

    private void recordPlannedEnd(Long actorId, AttendanceEntity checkIn, LocalDateTime endTime) {
        LocalDateTime before = checkIn.getEndTime();
        if (Objects.equals(before, endTime)) {
            return;
        }
        if (shiftFinder.workingElsewhere(checkIn.getUserEntity().getId(), checkIn.getInttCd(), LocalDateTime.now())) {
            throw new BusinessException("다른 병원에서 근무 중이라 이 병원의 근무 종료 예정 시각을 바꿀 수 없습니다.");
        }
        auditService.logAuditRequired(actorId, "UPDATE", "AttendancePlannedEnd", String.valueOf(checkIn.getAttendanceId()),
                Map.of("endTime", before == null ? "" : before.toString()),
                Map.of("endTime", endTime.toString(), "institution", checkIn.getInttCd()), null, null);
    }

    public AttendanceResponse getAttendance(Long attendanceId, Long userId) {
        AttendanceEntity attendance = attendanceRepository.findByAttendanceId(attendanceId)
                .orElseThrow(() -> new NotFoundException("근태 기록을 찾을 수 없습니다."));

        if (TenantContext.isAdmin()) {
            TenantGuard.requireOwned(attendance, "근태 기록을 찾을 수 없습니다.");
        } else if (!attendance.getUserEntity().getId().equals(userId)) {
            throw new IllegalArgumentException("본인의 근태 기록만 조회할 수 있습니다.");
        }

        return AttendanceResponse.from(attendance);
    }

    public List<AttendanceResponse> getMyAttendances(Long userId) {
        List<AttendanceEntity> attendances = attendanceRepository.findByUserEntity_Id(userId);
        return attendances.stream()
                .map(AttendanceResponse::from)
                .collect(Collectors.toList());
    }

    public List<AttendanceResponse> getAllAttendances(Long userId) {
        if (!TenantContext.isAdmin()) {
            return getMyAttendances(userId);
        }

        List<AttendanceEntity> attendances = attendanceRepository.findByInttCd(TenantContext.requireTenantId());
        return attendances.stream()
                .map(AttendanceResponse::from)
                .collect(Collectors.toList());
    }

    public List<AttendanceResponse> getAttendancesByDate(Long userId, LocalDate date) {
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = DayEnd.of(date);

        if (!TenantContext.isAdmin()) {
            List<AttendanceEntity> attendances = attendanceRepository
                    .findByUserEntity_IdAndAttendanceTime_ValueBetween(userId, start, end);
            return attendances.stream()
                    .map(AttendanceResponse::from)
                    .collect(Collectors.toList());
        }

        List<AttendanceEntity> attendances = attendanceRepository
                .findByAttendanceTime_ValueBetweenAndInttCd(start, end, TenantContext.requireTenantId());
        return attendances.stream()
                .map(AttendanceResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceResponse updateAttendance(Long attendanceId, Long userId, AttendanceRegisterRequest request) {
        Long ownerId = attendanceRepository.findOwnerId(attendanceId)
                .orElseThrow(() -> new NotFoundException("근태 기록을 찾을 수 없습니다."));
        if (!TenantContext.isAdmin() && !ownerId.equals(userId)) {
            throw new IllegalArgumentException("본인의 근태 기록만 수정할 수 있습니다.");
        }
        userRepository.findWithLockById(ownerId);
        AttendanceEntity attendance = attendanceRepository.findWithLockByAttendanceId(attendanceId)
                .orElseThrow(() -> new NotFoundException("근태 기록을 찾을 수 없습니다."));

        if (TenantContext.isAdmin()) {
            TenantGuard.requireOwned(attendance, "근태 기록을 찾을 수 없습니다.");
        }

        attendanceDomainService.validateAttendanceTime(
                request.getAttendanceType(),
                request.getAttendanceTime(),
                request.getEndTime()
        );
        if (attendance.getAttendanceType() == AttendanceType.CHECK_IN) {
            attendanceDomainService.requirePlannedEnd(
                    shiftFinder.find(ownerId, attendance.getInttCd()), attendance, request.getEndTime(), LocalDateTime.now());
            recordPlannedEnd(userId, attendance, request.getEndTime());
        } else {
            attendanceDomainService.requireEndUnchanged(attendance, request.getEndTime(), LocalDateTime.now());
        }

        attendance.updateEndTime(request.getEndTime());
        attendance.updateLocation(request.getLocation());
        attendance.updateRemarks(request.getRemarks());

        return AttendanceResponse.from(attendance);
    }

    @Transactional
    public LeaveResponse registerLeave(Long userId, LeaveRegisterRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));

        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new IllegalArgumentException("종료 날짜는 시작 날짜 이후여야 합니다.");
        }

        LeaveEntity leave = LeaveEntity.builder()
                .userEntity(user)
                .leaveType(request.getLeaveType())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .reason(request.getReason())
                .status("PENDING")
                .build();

        LeaveEntity saved = leaveRepository.save(leave);
        return LeaveResponse.from(saved);
    }

    public List<LeaveResponse> getMyLeaves(Long userId) {
        List<LeaveEntity> leaves = leaveRepository.findByUserEntity_Id(userId);
        return leaves.stream()
                .map(LeaveResponse::from)
                .collect(Collectors.toList());
    }

    public List<LeaveResponse> getAllLeaves(Long userId) {
        if (!permissions.isAllowed(userId, OperationPermission.LEAVE_APPROVE)) {
            return getMyLeaves(userId);
        }

        List<LeaveEntity> leaves = leaveRepository.findByInttCd(TenantContext.requireTenantId());
        return leaves.stream()
                .map(LeaveResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional
    public LeaveResponse approveLeave(Long actorId, Long leaveId) {
        LeaveEntity leave = requireDecidableLeave(actorId, leaveId);
        String before = leave.getStatus();

        leave.approve();
        leaveHistoryRepository.save(new LeaveHistoryEntity(leave.getInttCd(), leaveId, LeaveAction.APPROVED, actorId, null));
        auditService.logAuditRequired(actorId, "APPROVE", "Leave", String.valueOf(leaveId),
                Map.of("status", before),
                Map.of("status", leave.getStatus(), "institution", leave.getInttCd()), null, null);
        return LeaveResponse.from(leave);
    }

    @Transactional
    public LeaveResponse rejectLeave(Long actorId, Long leaveId) {
        LeaveEntity leave = requireDecidableLeave(actorId, leaveId);
        String before = leave.getStatus();

        leave.reject();
        leaveHistoryRepository.save(new LeaveHistoryEntity(leave.getInttCd(), leaveId, LeaveAction.REJECTED, actorId, null));
        auditService.logAuditRequired(actorId, "REJECT", "Leave", String.valueOf(leaveId),
                Map.of("status", before),
                Map.of("status", leave.getStatus(), "institution", leave.getInttCd()), null, null);
        return LeaveResponse.from(leave);
    }

    @Transactional
    public LeaveResponse cancelLeave(Long actorId, Long leaveId, String cancelReason) {
        LeaveEntity leave = requireLeaveToProcess(actorId, leaveId);
        if (!leave.isApproved()) {
            throw new BusinessException("승인된 휴진만 취소할 수 있습니다.");
        }
        String reason = cancelReason.trim();
        leave.cancel();
        leaveHistoryRepository.save(new LeaveHistoryEntity(leave.getInttCd(), leaveId, LeaveAction.CANCELLED, actorId, reason));
        auditService.logAuditRequired(actorId, "CANCEL", "Leave", String.valueOf(leaveId),
                Map.of("status", "APPROVED"),
                Map.of("status", leave.getStatus(), "institution", leave.getInttCd(), "reason", reason), null, null);
        return LeaveResponse.from(leave);
    }

    @Transactional(readOnly = true)
    public List<LeaveHistoryResponse> getLeaveHistory(Long actorId, Long leaveId) {
        permissions.require(actorId, OperationPermission.LEAVE_APPROVE);
        String institution = TenantContext.requireTenantId();
        leaveRepository.findOwnerId(leaveId, institution)
                .orElseThrow(() -> new NotFoundException("휴가 신청을 찾을 수 없습니다."));
        List<LeaveHistoryEntity> histories = leaveHistoryRepository.findByLeaveIdAndInttCdOrderByHistoryIdAsc(leaveId, institution);
        Map<Long, String> names = userRepository.findAllById(
                        histories.stream().map(LeaveHistoryEntity::getActorId).distinct().toList()).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        return histories.stream()
                .map(history -> new LeaveHistoryResponse(history.getAction(), names.get(history.getActorId()),
                        history.getReason(), history.getOccurredAt()))
                .toList();
    }

    private LeaveEntity requireDecidableLeave(Long actorId, Long leaveId) {
        LeaveEntity leave = requireLeaveToProcess(actorId, leaveId);
        if (!leave.isPending()) {
            throw new BusinessException("이미 처리한 휴가 신청입니다.");
        }
        return leave;
    }

    private LeaveEntity requireLeaveToProcess(Long actorId, Long leaveId) {
        permissions.require(actorId, OperationPermission.LEAVE_APPROVE);
        String institution = TenantContext.requireTenantId();
        leaveRepository.findOwnerId(leaveId, institution)
                .ifPresent(ownerId -> doctorLeaveFinder.lock(institution, ownerId));
        LeaveEntity leave = TenantGuard.requireOwned(
                leaveRepository.findWithLockByLeaveId(leaveId).orElse(null), "휴가 신청을 찾을 수 없습니다.");
        if (leave.getUserEntity().getId().equals(actorId)) {
            throw new ForbiddenException("자기 휴가 신청은 처리할 수 없습니다.");
        }
        return leave;
    }
}
