package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInRejectionEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRejectionRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AssignmentRequestService {

    private final CheckInRepository checkInRepository;
    private final CheckInRejectionRepository rejectionRepository;
    private final OperationPermissionGate permissions;
    private final AssignmentNotifier assignmentNotifier;
    private final AuditService auditService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void request(Long actorId, Long checkInId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        String institution = TenantContext.requireTenantId();
        CheckInEntity checkIn = checkInRepository.findByCheckInIdAndInttCdForUpdate(checkInId, institution)
                .orElseThrow(() -> new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId));
        boolean assigned = checkIn.getUserEntity() != null && checkIn.getUserEntity().getRole() == RoleType.DOCTOR;
        if (checkIn.getCheckInStatus() != CheckInStatus.PENDING || assigned) {
            throw new BusinessException("배정을 기다리는 접수가 아닙니다.");
        }
        if (checkIn.getDepartmentEntity() == null) {
            throw new BusinessException("진료과가 없는 접수는 배정을 요청할 수 없습니다.");
        }
        Long rejectorId = rejectionRepository.findByCheckInId(checkInId).stream()
                .max(Comparator.comparing(CheckInRejectionEntity::getRejectedAt))
                .map(CheckInRejectionEntity::getUserId)
                .orElse(null);
        assignmentNotifier.requestAssignment(checkIn, rejectorId);
        auditService.logAuditRequired(actorId, "REQUEST", "CheckInAssignment", String.valueOf(checkInId),
                null, Map.of("institution", institution), null, null);
    }
}
