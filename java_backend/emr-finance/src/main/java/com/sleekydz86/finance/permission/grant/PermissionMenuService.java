package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PermissionMenuService {

    private final FinancePermissionService permissionService;
    private final FinancePermissionGrantRepository grantRepository;
    private final UserMembershipQuery userQuery;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public PermissionMenuBoard board(Long actorId) {
        String institution = TenantContext.requireTenantId();
        permissionService.require(actorId, FinancePermission.PERMISSION_MANAGE);
        Map<Long, Set<FinancePermission>> held = grantRepository.findActiveByInstitution(institution).stream()
                .collect(Collectors.groupingBy(FinancePermissionGrantRepository.ActiveGrant::getUserId,
                        Collectors.mapping(FinancePermissionGrantRepository.ActiveGrant::getPermission,
                                Collectors.toCollection(() -> EnumSet.noneOf(FinancePermission.class)))));
        Set<FinancePermission> delegable = EnumSet.copyOf(Arrays.asList(FinancePermission.values()));
        if (!TenantContext.isAdmin()) {
            delegable.retainAll(held.getOrDefault(actorId, Set.of()));
            if (userQuery.findById(actorId).map(UserEntity::getRole).orElse(null) == RoleType.STAFF) {
                delegable.addAll(FinancePermissionService.STAFF_DUTIES);
            }
            if (delegable.contains(FinancePermission.SURVEY_MANAGE)) {
                delegable.add(FinancePermission.SURVEY_VIEW);
            }
        }
        return new PermissionMenuBoard(
                Arrays.stream(PermissionMenu.values())
                        .map(menu -> new PermissionMenuBoard.Menu(menu, menu.view(), menu.permissions(),
                                menu.permissions().stream().filter(delegable::contains).toList(), menu.requiresView()))
                        .toList(),
                userQuery.findActiveByInstitution(institution).stream()
                        .filter(user -> FinancePermissionService.isGrantableRole(user) && user.getRole() != RoleType.STAFF)
                        .filter(user -> !user.getId().equals(actorId))
                        .map(user -> new PermissionMenuBoard.Member(user.getId(), user.getName(), user.getRole().name(),
                                held.getOrDefault(user.getId(), Set.of())))
                        .toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void change(Long actorId, Long targetUserId, PermissionMenu menu, Set<FinancePermission> before,
                       Set<FinancePermission> after, Set<FinancePermission> kept, Set<PermissionMenu> affectedMenus,
                       String reason) {
        String institution = TenantContext.requireTenantId();
        permissionService.require(actorId, FinancePermission.PERMISSION_MANAGE);
        FinancePermissionService.requireReason(reason);
        if (!TenantContext.isAdmin() && (before.contains(FinancePermission.PERMISSION_MANAGE)
                || after.contains(FinancePermission.PERMISSION_MANAGE))) {
            permissionService.recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("업무 권한 관리 권한은 시스템 관리자만 바꿀 수 있습니다.");
        }
        requireValidSelection(menu, before);
        requireValidSelection(menu, after);
        if (menu.requiresView() && !after.isEmpty() && !after.contains(menu.view())) {
            throw new BusinessException("메뉴의 업무를 주려면 조회 권한이 함께 있어야 합니다.");
        }
        if (targetUserId.equals(actorId)) {
            permissionService.recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("자기 자신의 메뉴는 바꿀 수 없습니다.");
        }
        if (!TenantContext.isAdmin()) {
            for (FinancePermission permission : menu.permissions()) {
                if (after.contains(permission) && (!before.contains(permission)
                        || menu.requiresView() && !before.contains(menu.view()))) {
                    permissionService.requireDelegable(actorId, permission, institution);
                }
            }
        }
        userQuery.lockMembership(targetUserId, institution);
        if (!permissionService.belongs(targetUserId, institution)) {
            permissionService.recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new NotFoundException("현재 기관 소속 사용자가 아닙니다.");
        }
        permissionService.requireGrantable(targetUserId);
        if (userQuery.findById(targetUserId).filter(user -> user.getRole() == RoleType.STAFF).isPresent()) {
            throw new BusinessException("원무 직원의 권한은 권한 부여에서 관리합니다.");
        }
        apply(actorId, targetUserId, menu, before, after, kept, affectedMenus, reason.trim(), institution);
    }

    private void apply(Long actorId, Long targetUserId, PermissionMenu menu, Set<FinancePermission> before,
                       Set<FinancePermission> after, Set<FinancePermission> kept, Set<PermissionMenu> affectedMenus,
                       String reason, String institution) {
        List<FinancePermissionGrant> grants = grantRepository
                .findByInstitutionCodeAndUserIdAndActiveMarker(institution, targetUserId, 1).stream()
                .sorted(Comparator.comparing(FinancePermissionGrant::getGrantId))
                .toList();
        Set<FinancePermission> held = grants.stream().map(FinancePermissionGrant::getPermission)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(FinancePermission.class)));
        Set<FinancePermission> current = select(menu, held::contains);
        Set<FinancePermission> shared = select(menu, permission -> after.isEmpty() && held.contains(permission)
                && menu.isSharedWithOpenMenu(permission, held));
        if (!current.equals(before) || kept != null && !shared.equals(kept)) {
            throw new DuplicateException("다른 사람이 먼저 권한을 바꿨습니다. 새로 고친 뒤 다시 확인해 주세요.");
        }
        Set<FinancePermission> added = select(menu, permission -> after.contains(permission) && !held.contains(permission));
        Set<FinancePermission> removed = select(menu, permission -> held.contains(permission) && !after.contains(permission)
                && !shared.contains(permission));
        if (added.isEmpty() && removed.isEmpty()) {
            throw new BusinessException("바뀐 권한이 없습니다.");
        }
        if (!FinancePermissionService.SURVEY_PERMISSIONS.containsAll(removed) && !TenantContext.isAdmin()
                && permissionService.managesPeople(targetUserId)) {
            permissionService.recordDenial(actorId, FinancePermission.PERMISSION_MANAGE);
            throw new ForbiddenException("다른 운영 담당자의 권한은 시스템 관리자만 회수할 수 있습니다.");
        }
        permissionService.requireConfirmedMenus(targetUserId, institution, held, removed, affectedMenus);
        LocalDateTime now = LocalDateTime.now();
        for (FinancePermission permission : added) {
            grantRepository.saveAndFlush(FinancePermissionGrant.grant(institution, targetUserId, permission, actorId, reason, now));
        }
        for (FinancePermissionGrant grant : grants) {
            if (removed.contains(grant.getPermission())
                    && grantRepository.revokeIfActive(grant.getGrantId(), institution, actorId, now) != 1) {
                throw new DuplicateException("다른 사람이 먼저 권한을 바꿨습니다. 새로 고친 뒤 다시 확인해 주세요.");
            }
        }
        Set<FinancePermission> result = EnumSet.noneOf(FinancePermission.class);
        result.addAll(held);
        result.addAll(added);
        result.removeAll(removed);
        auditService.logAuditRequired(actorId, "UPDATE", "FinancePermissionMenu", String.valueOf(targetUserId),
                snapshot(institution, targetUserId, menu, held, null),
                snapshot(institution, targetUserId, menu, result, reason), null, null);
    }

    private static void requireValidSelection(PermissionMenu menu, Set<FinancePermission> selected) {
        if (!menu.permissions().containsAll(selected)) {
            throw new BusinessException("선택한 메뉴에 없는 권한입니다.");
        }
    }

    private static Set<FinancePermission> select(PermissionMenu menu, Predicate<FinancePermission> condition) {
        return menu.permissions().stream().filter(condition)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(FinancePermission.class)));
    }

    private static Map<String, Object> snapshot(String institution, Long targetUserId, PermissionMenu menu,
                                                Set<FinancePermission> permissions, String reason) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("institution", institution);
        values.put("targetUserId", targetUserId);
        values.put("menu", menu.name());
        values.put("permissions", permissions.stream().map(Enum::name).toList());
        if (reason != null) {
            values.put("reason", reason);
        }
        return values;
    }
}
