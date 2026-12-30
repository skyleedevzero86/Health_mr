package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    static final Set<FinancePermission> SURVEY_PERMISSIONS =
            Set.of(FinancePermission.SURVEY_VIEW, FinancePermission.SURVEY_MANAGE);
    static final Set<FinancePermission> STAFF_DUTIES = Set.of(
            FinancePermission.PAYMENT_VIEW, FinancePermission.PAYMENT_REGISTER,
            FinancePermission.PAYMENT_RECOVERY_VIEW, FinancePermission.PAYMENT_RECOVERY_RETRY,
            FinancePermission.FEE_VIEW, FinancePermission.FEE_BILL, FinancePermission.PARKING_VIEW);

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
        return userId != null && belongs(userId, institution) && isUsableStaff(userId)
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

    @Transactional(isolation = Isolation.READ_COMMITTED)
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
            for (FinancePermission opened : openedBy(permission, targetUserId, institution)) {
                requireDelegable(actorId, opened, institution);
            }
        }
        requireGrantable(targetUserId);
        requireReason(reason);
        userQuery.lockMembership(targetUserId, institution);
        if (!belongs(targetUserId, institution) || userQuery.lockActiveRole(targetUserId).isEmpty()) {
            throw new BusinessException("사용 중인 직원에게만 권한을 줄 수 있습니다.");
        }
        if (STAFF_DUTIES.contains(permission) && hasRole(targetUserId, RoleType.STAFF)) {
            throw new BusinessException("원무 직원이 이미 할 수 있는 업무입니다.");
        }
        if (permission == FinancePermission.SURVEY_VIEW && hasRole(targetUserId, RoleType.STAFF)) {
            throw new BusinessException("원무 직원에게는 설문 조회 대신 설문 관리 권한을 주세요.");
        }
        if (grantRepository.existsByInstitutionCodeAndUserIdAndPermissionAndActiveMarker(
                institution, targetUserId, permission, 1)) {
            throw new BusinessException("이미 부여된 권한입니다.");
        }
        FinancePermissionGrant saved = grantRepository.saveAndFlush(FinancePermissionGrant.grant(
                institution, targetUserId, permission, actorId, reason.trim(), LocalDateTime.now()));
        auditService.logAuditRequired(actorId, "CREATE", "FinancePermissionGrant",
                String.valueOf(saved.getGrantId()), snapshot(saved, false, null), snapshot(saved, true, reason), null, null);
        return saved;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revoke(Long actorId, Long grantId, Set<PermissionMenu> affectedMenus, String reason) {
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
            if (ADMIN_ONLY_PERMISSIONS.contains(revoked) || (!own && !SURVEY_PERMISSIONS.contains(revoked)
                    && managesPeople(grant.getUserId()))) {
                recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
                throw new ForbiddenException("업무 권한 관리와 직원 관리 권한과 다른 운영 담당자의 권한은 시스템 관리자만 회수할 수 있습니다.");
            }
        }
        if (PermissionMenu.contains(revoked)) {
            userQuery.lockMembership(grant.getUserId(), institution);
            Set<FinancePermission> held = grantRepository
                    .findByInstitutionCodeAndUserIdAndActiveMarker(institution, grant.getUserId(), 1).stream()
                    .map(FinancePermissionGrant::getPermission)
                    .collect(Collectors.toSet());
            if (!held.contains(revoked)) {
                throw new BusinessException("이미 회수한 권한입니다.");
            }
            requireConfirmedMenus(grant.getUserId(), institution, held, Set.of(revoked), affectedMenus);
        }
        if (grantRepository.revokeIfActive(grantId, institution, actorId, LocalDateTime.now()) != 1) {
            throw new BusinessException("이미 회수한 권한입니다.");
        }
        auditService.logAuditRequired(actorId, "UPDATE", "FinancePermissionGrant",
                String.valueOf(grantId), snapshot(grant, true, null), snapshot(grant, false, reason), null, null);
    }

    @Transactional(readOnly = true)
    public boolean managesPeople(Long userId) {
        return grantRepository.existsByUserIdAndPermissionInAndActiveMarker(userId,
                OPERATOR_PERMISSIONS, 1);
    }

    @Transactional
    public void revokeAll(Long actorId, Long userId, String reason) {
        revokeEach(actorId, grantRepository.findByUserIdAndActiveMarkerOrderByGrantId(userId, 1), reason);
    }

    @Transactional
    public void revokeIn(Long actorId, Long userId, String institution, String reason) {
        revokeEach(actorId, grantRepository.findByUserIdAndActiveMarkerOrderByGrantId(userId, 1).stream()
                .filter(grant -> institution.equals(grant.getInstitutionCode())).toList(), reason);
    }

    private void revokeEach(Long actorId, List<FinancePermissionGrant> grants, String reason) {
        for (FinancePermissionGrant grant : grants) {
            if (grantRepository.revokeIfActive(grant.getGrantId(), grant.getInstitutionCode(), actorId, LocalDateTime.now()) == 1) {
                auditService.logAuditRequired(actorId, "UPDATE", "FinancePermissionGrant", String.valueOf(grant.getGrantId()),
                        snapshot(grant, true, null), snapshot(grant, false, reason), null, null);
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

    private static Map<String, Object> snapshot(FinancePermissionGrant grant, boolean active, String reason) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("institution", grant.getInstitutionCode());
        values.put("targetUserId", grant.getUserId());
        values.put("permission", grant.getPermission().name());
        values.put("active", active);
        if (reason != null) {
            values.put("reason", reason.trim());
        }
        return values;
    }

    void requireConfirmedMenus(Long targetUserId, String institution, Set<FinancePermission> held,
                               Set<FinancePermission> removed, Set<PermissionMenu> confirmed) {
        boolean shared = removed.stream().anyMatch(PermissionMenu::isShared);
        if (confirmed == null) {
            if (shared) {
                throw new BusinessException("여러 메뉴가 함께 쓰는 권한은 영향받는 메뉴를 확인해야 회수할 수 있습니다. 화면을 새로 고친 뒤 다시 확인해 주세요.");
            }
            return;
        }
        Optional<RoleType> role = shared ? userQuery.lockActiveRole(targetUserId)
                : userQuery.findById(targetUserId)
                .filter(user -> user.getAccountStatus() == AccountStatus.ACTIVE)
                .map(UserEntity::getRole);
        Set<PermissionMenu> affected = belongs(targetUserId, institution)
                ? role.filter(FinancePermissionService::isGrantableRole)
                .map(value -> PermissionMenu.affectedBy(removed, held, value)).orElse(Set.of())
                : Set.of();
        if (!affected.equals(confirmed)) {
            throw new DuplicateException("영향받는 메뉴가 확인한 내용과 다릅니다. 최신 내용을 확인한 뒤 다시 회수해 주세요.");
        }
    }

    void requireDelegable(Long actorId, FinancePermission permission, String institution) {
        if (lockActiveManagers(institution).stream()
                .noneMatch(manager -> manager.getUserId().equals(actorId))) {
            throw new ForbiddenException(DENIED_MESSAGE);
        }
        if (ADMIN_ONLY_PERMISSIONS.contains(permission)) {
            recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("권한 관리와 직원 관리 권한은 시스템 관리자만 줄 수 있습니다.");
        }
        if (!(STAFF_DUTIES.contains(permission) && hasRole(actorId, RoleType.STAFF))
                && !holdsLocked(actorId, permission, institution)
                && !(permission == FinancePermission.SURVEY_VIEW
                && holdsLocked(actorId, FinancePermission.SURVEY_MANAGE, institution))) {
            recordDenial(actorId, permission);
            throw new ForbiddenException("자신이 가진 권한만 다른 직원에게 줄 수 있습니다.");
        }
    }

    private List<FinancePermission> openedBy(FinancePermission permission, Long targetUserId, String institution) {
        return Stream.of(PermissionMenu.values())
                .filter(menu -> menu.requiresView() && menu.view() == permission)
                .flatMap(menu -> grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker(institution, targetUserId, 1)
                        .stream()
                        .map(FinancePermissionGrant::getPermission)
                        .filter(menu.permissions()::contains))
                .toList();
    }

    private boolean holdsLocked(Long userId, FinancePermission permission, String institution) {
        return grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker(institution, userId, 1).stream()
                .filter(grant -> grant.getPermission() == permission)
                .anyMatch(grant -> grantRepository.lockActiveById(grant.getGrantId(), institution).isPresent());
    }

    private boolean hasRole(Long userId, RoleType role) {
        return userQuery.findById(userId).filter(user -> user.getRole() == role).isPresent();
    }

    void requireGrantable(Long targetUserId) {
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

    static boolean isGrantableRole(UserEntity user) {
        return isGrantableRole(user.getRole());
    }

    private static boolean isGrantableRole(RoleType role) {
        return role != RoleType.ADMIN && role != RoleType.WAIT;
    }

    static void requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 200) {
            throw new BusinessException("사유를 1자에서 200자로 입력해 주세요.");
        }
    }

    private List<FinancePermissionGrant> lockActiveManagers(String institution) {
        return grantRepository.findActiveIdsInLockOrder(institution, FinancePermission.PERMISSION_MANAGE).stream()
                .map(grantId -> grantRepository.lockActiveById(grantId, institution))
                .flatMap(Optional::stream)
                .toList();
    }

    boolean belongs(Long userId, String institution) {
        return userQuery.findByUserIdAndInstitutionCode(userId, institution).isPresent();
    }

    void recordDenial(Long userId, FinancePermission permission) {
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
