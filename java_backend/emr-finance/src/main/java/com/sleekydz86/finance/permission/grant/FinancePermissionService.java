package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class FinancePermissionService {

    private static final List<FinancePermission> ADMIN_ONLY_PERMISSIONS =
            List.of(FinancePermission.PERMISSION_MANAGE, FinancePermission.STAFF_MANAGE);
    private static final List<FinancePermission> OPERATOR_PERMISSIONS = List.of(
            FinancePermission.PERMISSION_MANAGE, FinancePermission.STAFF_MANAGE, FinancePermission.LEAVE_APPROVE,
            FinancePermission.SURVEY_MANAGE, FinancePermission.STATISTICS_VIEW, FinancePermission.OPERATION_STATUS_VIEW);

    private static final Logger log = LoggerFactory.getLogger(FinancePermissionService.class);
    private static final String DENIED_MESSAGE = "이 작업을 할 권한이 없습니다.";

    private final FinancePermissionGrantRepository grantRepository;
    private final FinancePermissionDenialRecorder denialRecorder;
    private final UserMembershipQuery userQuery;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public boolean isAllowed(Long userId, FinancePermission permission) {
        String institution = TenantContext.requireTenantId();
        if (TenantContext.isAdmin()) {
            return userId != null;
        }
        return userId != null && belongs(userId, institution)
                && grantRepository.existsByInstitutionCodeAndUserIdAndPermissionAndActiveMarker(
                institution, userId, permission, 1);
    }

    public void require(Long userId, FinancePermission permission) {
        if (isAllowed(userId, permission)) {
            return;
        }
        recordDenial(userId, permission);
        throw new ForbiddenException(DENIED_MESSAGE);
    }

    @Transactional
    public FinancePermissionGrant grant(Long actorId, Long targetUserId, FinancePermission permission, String reason) {
        String institution = TenantContext.requireTenantId();
        require(actorId, FinancePermission.PERMISSION_MANAGE);
        if (actorId.equals(targetUserId)) {
            recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("자기 자신에게는 권한을 줄 수 없습니다.");
        }
        if (targetUserId == null || !belongs(targetUserId, institution)) {
            recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new NotFoundException("현재 기관 소속 사용자가 아닙니다.");
        }
        if (!TenantContext.isAdmin()) {
            requireDelegable(actorId, permission, institution);
        }
        requireGrantable(targetUserId);
        requireReason(reason);
        if (grantRepository.existsByInstitutionCodeAndUserIdAndPermissionAndActiveMarker(
                institution, targetUserId, permission, 1)) {
            throw new BusinessException("이미 부여된 권한입니다.");
        }
        FinancePermissionGrant saved = grantRepository.saveAndFlush(FinancePermissionGrant.grant(
                institution, targetUserId, permission, actorId, reason.trim(), LocalDateTime.now()));
        auditService.logAuditRequired(actorId, "CREATE", "FinancePermissionGrant",
                String.valueOf(saved.getGrantId()), null, "권한 부여 " + permission.name(), null, null);
        return saved;
    }

    @Transactional
    public void revoke(Long actorId, Long grantId, String reason) {
        String institution = TenantContext.requireTenantId();
        require(actorId, FinancePermission.PERMISSION_MANAGE);
        requireReason(reason);
        FinancePermissionGrant grant = grantRepository.findByGrantIdAndInstitutionCode(grantId, institution)
                .orElseThrow(() -> new NotFoundException("권한 부여 내역을 찾을 수 없습니다."));
        if (!grant.isActive()) {
            throw new BusinessException("이미 회수한 권한입니다.");
        }
        FinancePermission revoked = grant.getPermission();
        if (!TenantContext.isAdmin()) {
            boolean own = grant.getUserId().equals(actorId);
            if (revoked == FinancePermission.STAFF_MANAGE || (!own && managesPeople(grant.getUserId()))) {
                recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
                throw new ForbiddenException("직원 관리 권한과 다른 운영 담당자의 권한은 시스템 관리자만 회수할 수 있습니다.");
            }
            if (revoked == FinancePermission.PERMISSION_MANAGE) {
                requireAnotherManager(actorId, grantId, institution);
            }
        }
        if (grantRepository.revokeIfActive(grantId, institution, actorId, LocalDateTime.now()) != 1) {
            throw new BusinessException("이미 회수한 권한입니다.");
        }
        auditService.logAuditRequired(actorId, "UPDATE", "FinancePermissionGrant",
                String.valueOf(grantId), "권한 부여 상태", "권한 회수 " + revoked.name() + " 사유 " + reason.trim(), null, null);
    }

    @Transactional(readOnly = true)
    public boolean managesPeople(Long userId) {
        return grantRepository.existsByUserIdAndPermissionInAndActiveMarker(userId,
                OPERATOR_PERMISSIONS, 1);
    }

    @Transactional
    public void revokeAll(Long actorId, Long userId, String reason) {
        for (FinancePermissionGrant grant : grantRepository.findByUserIdAndActiveMarkerOrderByGrantId(userId, 1)) {
            if (grantRepository.revokeIfActive(grant.getGrantId(), grant.getInstitutionCode(), actorId, LocalDateTime.now()) == 1) {
                auditService.logAuditRequired(actorId, "UPDATE", "FinancePermissionGrant", String.valueOf(grant.getGrantId()),
                        "권한 부여 상태", "권한 회수 " + grant.getPermission().name() + " 사유 " + reason, null, null);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<FinancePermission> mine(Long userId) {
        if (userId == null) {
            return List.of();
        }
        if (TenantContext.isAdmin()) {
            return TenantContext.getTenantId() == null ? List.of() : List.of(FinancePermission.values());
        }
        String institution = TenantContext.requireTenantId();
        if (!belongs(userId, institution)) {
            return List.of();
        }
        return grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker(institution, userId, 1).stream()
                .map(FinancePermissionGrant::getPermission)
                .toList();
    }

    @Transactional(readOnly = true)
    public FinancePermissionBoard board(Long actorId) {
        String institution = TenantContext.requireTenantId();
        require(actorId, FinancePermission.PERMISSION_MANAGE);
        List<UserEntity> members = userQuery.findActiveByInstitution(institution).stream()
                .filter(FinancePermissionService::isGrantableRole)
                .toList();
        List<FinancePermissionGrant> grants = grantRepository.findByInstitutionCodeOrderByGrantIdDesc(institution);
        Map<Long, String> names = userQuery.findAllById(grants.stream()
                        .flatMap(grant -> Stream.of(grant.getUserId(), grant.getGrantedBy(), grant.getRevokedBy()))
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName, (first, second) -> first));
        return new FinancePermissionBoard(
                members.stream()
                        .map(user -> new FinancePermissionBoard.Member(user.getId(), user.getName(),
                                user.getRole().name(), user.getId().equals(actorId)))
                        .toList(),
                grants.stream()
                        .map(grant -> new FinancePermissionBoard.Grant(grant.getGrantId(), grant.getUserId(),
                                names.get(grant.getUserId()), grant.getPermission().name(), grant.isActive(),
                                names.get(grant.getGrantedBy()), grant.getGrantedAt(), grant.getGrantReason(),
                                grant.getRevokedBy() != null ? names.get(grant.getRevokedBy()) : null,
                                grant.getRevokedAt()))
                        .toList());
    }

    private void requireDelegable(Long actorId, FinancePermission permission, String institution) {
        if (lockActiveManagers(institution).stream()
                .noneMatch(manager -> manager.getUserId().equals(actorId))) {
            throw new ForbiddenException(DENIED_MESSAGE);
        }
        if (ADMIN_ONLY_PERMISSIONS.contains(permission)) {
            recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("권한 관리와 직원 관리 권한은 시스템 관리자만 줄 수 있습니다.");
        }
        if (!holdsLocked(actorId, permission, institution)) {
            recordDenial(actorId, permission);
            throw new ForbiddenException("자신이 가진 권한만 다른 직원에게 줄 수 있습니다.");
        }
    }

    private boolean holdsLocked(Long userId, FinancePermission permission, String institution) {
        return grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker(institution, userId, 1).stream()
                .filter(grant -> grant.getPermission() == permission)
                .anyMatch(grant -> grantRepository.lockActiveById(grant.getGrantId(), institution).isPresent());
    }

    private void requireGrantable(Long targetUserId) {
        if (!isUsableStaff(targetUserId)) {
            throw new BusinessException("사용 중인 직원에게만 권한을 줄 수 있습니다.");
        }
    }

    private boolean isUsableStaff(Long userId) {
        return userQuery.findById(userId)
                .filter(user -> user.getAccountStatus() == AccountStatus.ACTIVE)
                .filter(FinancePermissionService::isGrantableRole)
                .isPresent();
    }

    private static boolean isGrantableRole(UserEntity user) {
        return user.getRole() != RoleType.ADMIN && user.getRole() != RoleType.WAIT;
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 200) {
            throw new BusinessException("사유를 1자에서 200자로 입력해 주세요.");
        }
    }

    private void requireAnotherManager(Long actorId, Long grantId, String institution) {
        var managers = lockActiveManagers(institution);
        if (managers.stream().noneMatch(manager -> manager.getUserId().equals(actorId))) {
            recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException(DENIED_MESSAGE);
        }
        if (managers.stream()
                .filter(manager -> !manager.getGrantId().equals(grantId))
                .noneMatch(manager -> belongs(manager.getUserId(), institution) && isUsableStaff(manager.getUserId()))) {
            throw new BusinessException("기관의 마지막 권한 관리자는 회수할 수 없습니다.");
        }
    }

    private List<FinancePermissionGrant> lockActiveManagers(String institution) {
        return grantRepository.findActiveIdsInLockOrder(institution, FinancePermission.PERMISSION_MANAGE).stream()
                .map(grantId -> grantRepository.lockActiveById(grantId, institution))
                .flatMap(Optional::stream)
                .toList();
    }

    private boolean belongs(Long userId, String institution) {
        return userQuery.findByUserIdAndInstitutionCode(userId, institution).isPresent();
    }

    private void recordDenial(Long userId, FinancePermission permission) {
        if (userId == null) {
            return;
        }
        try {
            denialRecorder.record(TenantContext.requireTenantId(), userId, permission);
        } catch (RuntimeException error) {
            log.error("권한 거부 감사 기록에 실패했습니다. 권한은 거부합니다. 사용자 번호={} 기관={} 권한={} 오류 종류={}",
                    userId, TenantContext.getTenantId(), permission, error.getClass().getSimpleName());
        }
    }
}
