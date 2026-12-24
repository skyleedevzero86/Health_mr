package com.sleekydz86.domain.favorite.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.favorite.dto.WorkSiteRequest;
import com.sleekydz86.domain.favorite.dto.WorkSiteResponse;
import com.sleekydz86.domain.favorite.entity.WorkSiteEntity;
import com.sleekydz86.domain.favorite.repository.WorkSiteRepository;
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

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkSiteService {

    private static final int MAX_PER_ROLE = 10;
    private static final String ENTITY = "WorkSite";

    private final WorkSiteRepository repository;
    private final InstitutionRepository institutionRepository;
    private final UserRepository userRepository;
    private final OperationPermissionGate permissions;
    private final AuditService auditService;

    public List<WorkSiteResponse> findAll(Long actorId) {
        String institution = TenantContext.requireTenantId();
        RoleType role = roleOf(actorId);
        List<WorkSiteResponse> all = toResponses(repository.findByInttCdOrderBySiteId(institution));
        if (manages(actorId, role)) {
            return all;
        }
        return all.stream()
                .filter(site -> site.roles().contains(role))
                .map(site -> new WorkSiteResponse(site.id(), site.name(), site.url(), List.of(role)))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<WorkSiteResponse> create(Long actorId, WorkSiteRequest request) {
        String institution = manageableInstitution(actorId);
        List<WorkSiteEntity> sites = lockAndLoad(institution);
        String name = SiteAddress.name(request.name());
        String url = SiteAddress.url(request.url());
        checkAllowed(sites, null, url, request.roles());
        WorkSiteEntity site = repository.saveAndFlush(new WorkSiteEntity(institution, name, url, request.roles()));
        auditService.logAuditRequired(actorId, "CREATE", ENTITY, site.getSiteId().toString(), null, snapshot(site), null, null);
        return toResponses(repository.findByInttCdOrderBySiteId(institution));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<WorkSiteResponse> update(Long actorId, Long siteId, WorkSiteRequest request) {
        String institution = manageableInstitution(actorId);
        List<WorkSiteEntity> sites = lockAndLoad(institution);
        WorkSiteEntity site = find(sites, siteId);
        String name = SiteAddress.name(request.name());
        String url = SiteAddress.url(request.url());
        checkAllowed(sites, siteId, url, request.roles());
        Map<String, Object> before = snapshot(site);
        site.change(name, url, request.roles());
        Map<String, Object> after = snapshot(site);
        if (!before.equals(after)) {
            auditService.logAuditRequired(actorId, "UPDATE", ENTITY, siteId.toString(), before, after, null, null);
        }
        return toResponses(sites);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<WorkSiteResponse> remove(Long actorId, Long siteId) {
        String institution = manageableInstitution(actorId);
        List<WorkSiteEntity> sites = lockAndLoad(institution);
        WorkSiteEntity site = find(sites, siteId);
        repository.delete(site);
        auditService.logAuditRequired(actorId, "DELETE", ENTITY, siteId.toString(), snapshot(site), null, null, null);
        return toResponses(sites.stream().filter(other -> other != site).toList());
    }

    private List<WorkSiteEntity> lockAndLoad(String institution) {
        institutionRepository.findWithLockByInstitutionCode(institution)
                .orElseThrow(() -> new BusinessException("병원을 확인할 수 없습니다."));
        return repository.findByInttCdOrderBySiteId(institution);
    }

    private static WorkSiteEntity find(List<WorkSiteEntity> sites, Long siteId) {
        return sites.stream()
                .filter(site -> site.getSiteId().equals(siteId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("업무 사이트를 찾을 수 없습니다."));
    }

    private static void checkAllowed(List<WorkSiteEntity> sites, Long siteId, String url, Set<RoleType> roles) {
        if (roles.contains(RoleType.WAIT)) {
            throw new BusinessException("승인 대기 권한에는 업무 사이트를 보여 줄 수 없습니다.");
        }
        List<WorkSiteEntity> others = sites.stream()
                .filter(site -> !Objects.equals(site.getSiteId(), siteId))
                .toList();
        if (others.stream().anyMatch(site -> site.getUrl().equals(url))) {
            throw new DuplicateException("이미 등록한 주소입니다.");
        }
        for (RoleType role : roles) {
            if (others.stream().filter(site -> site.getRoles().contains(role)).count() >= MAX_PER_ROLE) {
                throw new BusinessException("업무 사이트는 권한마다 10개까지 등록할 수 있습니다.");
            }
        }
    }

    private static List<WorkSiteResponse> toResponses(List<WorkSiteEntity> sites) {
        return sites.stream()
                .map(site -> new WorkSiteResponse(site.getSiteId(), site.getName(), site.getUrl(), site.getRoles().stream().sorted().toList()))
                .toList();
    }

    private static Map<String, Object> snapshot(WorkSiteEntity site) {
        return Map.of("institution", site.getInttCd(), "siteName", site.getName(), "siteUrl", site.getUrl(),
                "roles", site.getRoles().stream().sorted().map(RoleType::name).toList());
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
            throw new ForbiddenException("업무 사이트는 시스템 관리자와 직원 관리 권한을 받은 원무만 바꿀 수 있습니다.");
        }
        return institution;
    }
}
