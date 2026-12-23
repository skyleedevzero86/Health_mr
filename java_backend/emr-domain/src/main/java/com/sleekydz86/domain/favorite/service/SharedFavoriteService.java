package com.sleekydz86.domain.favorite.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.favorite.dto.SharedFavoriteResponse;
import com.sleekydz86.domain.favorite.entity.SharedFavoriteEntity;
import com.sleekydz86.domain.favorite.repository.SharedFavoriteRepository;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SharedFavoriteService {

    private static final int MAX_PER_ROLE = 10;

    private final SharedFavoriteRepository repository;
    private final InstitutionRepository institutionRepository;
    private final UserRepository userRepository;
    private final OperationPermissionGate permissions;
    private final AuditService auditService;

    public List<SharedFavoriteResponse> findAll(Long actorId) {
        String institution = TenantContext.requireTenantId();
        RoleType role = roleOf(actorId);
        List<SharedFavoriteResponse> all = load(institution);
        if (manages(actorId, role)) {
            return all;
        }
        return all.stream()
                .filter(favorite -> favorite.roles().contains(role))
                .map(favorite -> new SharedFavoriteResponse(favorite.menuKey(), List.of(role)))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<SharedFavoriteResponse> save(Long actorId, String menuKey, Set<RoleType> roles) {
        String institution = manageableInstitution(actorId);
        if (!menuKey.matches("[a-z0-9-]{1,50}")) {
            throw new BusinessException("메뉴를 확인할 수 없습니다.");
        }
        if (roles.contains(RoleType.WAIT)) {
            throw new BusinessException("승인 대기 권한에는 즐겨찾기를 등록할 수 없습니다.");
        }
        institutionRepository.findWithLockByInstitutionCode(institution)
                .orElseThrow(() -> new BusinessException("병원을 확인할 수 없습니다."));
        List<SharedFavoriteResponse> before = load(institution);
        for (RoleType role : roles) {
            long others = before.stream()
                    .filter(favorite -> !favorite.menuKey().equals(menuKey) && favorite.roles().contains(role))
                    .count();
            if (others >= MAX_PER_ROLE) {
                throw new BusinessException("즐겨찾기는 권한마다 10개까지 등록할 수 있습니다.");
            }
        }
        int changed = repository.deleteOtherRoles(institution, menuKey, roles);
        for (RoleType role : roles) {
            changed += repository.insertIfAbsent(institution, role.name(), menuKey, LocalDateTime.now());
        }
        List<SharedFavoriteResponse> after = load(institution);
        if (changed > 0) {
            auditService.logAuditRequired(actorId, "UPDATE", "SharedFavorite", menuKey,
                    rolesOf(institution, before, menuKey), rolesOf(institution, after, menuKey), null, null);
        }
        return after;
    }

    @Transactional
    public List<SharedFavoriteResponse> remove(Long actorId, String menuKey) {
        String institution = manageableInstitution(actorId);
        List<SharedFavoriteResponse> before = load(institution);
        if (repository.deleteByMenuKey(institution, menuKey) > 0) {
            auditService.logAuditRequired(actorId, "DELETE", "SharedFavorite", menuKey, rolesOf(institution, before, menuKey), null, null, null);
        }
        return load(institution);
    }

    private List<SharedFavoriteResponse> load(String institution) {
        Map<String, List<RoleType>> roles = new LinkedHashMap<>();
        for (SharedFavoriteEntity favorite : repository.findByInttCdOrderByFavoriteId(institution)) {
            roles.computeIfAbsent(favorite.getMenuKey(), key -> new ArrayList<>()).add(favorite.getRoleType());
        }
        return roles.entrySet().stream()
                .map(entry -> new SharedFavoriteResponse(entry.getKey(), entry.getValue().stream().sorted().toList()))
                .toList();
    }

    private static Map<String, Object> rolesOf(String institution, List<SharedFavoriteResponse> favorites, String menuKey) {
        return Map.of("institution", institution, "roles", favorites.stream()
                .filter(favorite -> favorite.menuKey().equals(menuKey))
                .flatMap(favorite -> favorite.roles().stream())
                .map(RoleType::name)
                .toList());
    }

    private RoleType roleOf(Long actorId) {
        if (TenantContext.isAdmin()) {
            return RoleType.ADMIN;
        }
        return userRepository.findById(actorId).map(UserEntity::getRole)
                .orElseThrow(() -> new ForbiddenException("직원 정보를 확인할 수 없습니다."));
    }

    private boolean manages(Long actorId, RoleType role) {
        return role == RoleType.ADMIN
                || role == RoleType.STAFF && permissions.isAllowed(actorId, OperationPermission.STAFF_MANAGE);
    }

    private String manageableInstitution(Long actorId) {
        String institution = TenantContext.requireTenantId();
        if (!manages(actorId, roleOf(actorId))) {
            throw new ForbiddenException("즐겨찾기는 시스템 관리자와 직원 관리 권한을 받은 원무만 바꿀 수 있습니다.");
        }
        return institution;
    }
}
