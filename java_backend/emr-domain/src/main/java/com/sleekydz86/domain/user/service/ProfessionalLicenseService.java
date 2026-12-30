package com.sleekydz86.domain.user.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.auth.service.PasswordRecheckService;
import com.sleekydz86.domain.user.dto.LicenseLinkResponse;
import com.sleekydz86.domain.user.dto.LicenseRequest;
import com.sleekydz86.domain.user.entity.MedicalLicenseEntity;
import com.sleekydz86.domain.user.entity.MedicalProfessionalEntity;
import com.sleekydz86.domain.user.entity.ProfessionalAccountEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.MedicalLicenseRepository;
import com.sleekydz86.domain.user.repository.MedicalProfessionalRepository;
import com.sleekydz86.domain.user.repository.ProfessionalAccountRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.LicenseStatus;
import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
import com.sleekydz86.domain.user.type.RoleType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ProfessionalLicenseService {

    private static final String AUDIT_ENTITY = "PROFESSIONAL_LINK";

    private final MedicalProfessionalRepository professionalRepository;
    private final MedicalLicenseRepository licenseRepository;
    private final ProfessionalAccountRepository linkRepository;
    private final UserRepository userRepository;
    private final UserInstitutionRepository userInstitutionRepository;
    private final UserService userService;
    private final PasswordRecheckService passwordRecheckService;
    private final AuditService auditService;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public Optional<LicenseLinkResponse> of(Long actorId, Long userId) {
        UserEntity user = userService.getManageableUser(actorId, userId);
        return linkRepository.findTopByUserIdOrderByLinkIdDesc(userId)
                .map(link -> LicenseLinkResponse.of(link, license(link), user.getName(), user.getEmployeeNo(),
                        TenantContext.isAdmin(), null, null))
                .map(row -> TenantContext.isAdmin() ? row : row.withoutDecision());
    }

    @Transactional(readOnly = true)
    public Optional<LicenseLinkResponse> mine(Long userId) {
        TenantContext.requireTenantId();
        return linkRepository.findTopByUserIdOrderByLinkIdDesc(userId).map(link -> own(userId, link));
    }

    @Transactional(readOnly = true)
    public Page<LicenseLinkResponse> list(ProfessionalLinkStatus status, Pageable pageable) {
        requireAdminMode();
        Page<ProfessionalAccountEntity> links =
                linkRepository.findStaffLinks(TenantContext.requireTenantId(), status, pageable);
        List<Long> professionals = links.stream().map(ProfessionalAccountEntity::getProfessionalId).distinct().toList();
        List<ProfessionalAccountEntity> approved =
                linkRepository.findByProfessionalIdInAndLinkStatus(professionals, ProfessionalLinkStatus.APPROVED);
        Map<Long, MedicalLicenseEntity> licenses = licenseRepository.findByProfessionalIdInOrderByLicenseId(professionals).stream()
                .collect(Collectors.toMap(MedicalLicenseEntity::getProfessionalId, Function.identity(), (first, second) -> first));
        List<Long> userIds = Stream.concat(links.stream(), approved.stream())
                .map(ProfessionalAccountEntity::getUserId).distinct().toList();
        Map<Long, UserEntity> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, Function.identity()));
        return links.map(link -> {
            UserEntity user = users.get(link.getUserId());
            List<UserEntity> others = approved.stream()
                    .filter(other -> other.getProfessionalId().equals(link.getProfessionalId()))
                    .filter(other -> !other.getUserId().equals(link.getUserId()))
                    .map(other -> users.get(other.getUserId())).toList();
            return LicenseLinkResponse.of(link, licenses.get(link.getProfessionalId()), user.getName(), user.getEmployeeNo(), true,
                    others.size(), others.isEmpty() ? null : others.stream().allMatch(other -> samePerson(user, other)));
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void request(Long actorId, Long userId, LicenseRequest request) {
        if (actorId.equals(userId)) {
            throw new ForbiddenException("자기 면허는 직접 등록할 수 없습니다. 직원 관리 담당자에게 요청해 주세요.");
        }
        lock(userId);
        UserEntity user = userService.getManageableUser(actorId, userId);
        requireWorkingDoctor(user);
        linkRepository.findByActiveUser(userId).ifPresent(active -> {
            if (active.getLinkStatus() == ProfessionalLinkStatus.APPROVED) {
                throw new BusinessException("이미 확인된 면허가 있습니다. 바꾸려면 시스템 관리자가 먼저 연결을 끝내야 합니다.");
            }
            active.close(actorId, "새 요청으로 바뀜");
            linkRepository.saveAndFlush(active);
        });
        Long professionalId = licenseRepository.findByLicenseKindAndLicenseNumber(request.licenseKind(), request.licenseNumber())
                .orElseGet(() -> register(actorId, request)).getProfessionalId();
        ProfessionalAccountEntity link = linkRepository.saveAndFlush(
                ProfessionalAccountEntity.request(TenantContext.requireTenantId(), professionalId, userId, actorId));
        audit(actorId, "LICENSE_REQUEST", link);
    }

    public LicenseLinkResponse confirm(Long userId, Long linkId, String password) {
        TenantContext.requireTenantId();
        passwordRecheckService.require(userId, password);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return transaction.execute(status -> confirmLocked(userId, linkId));
    }

    private LicenseLinkResponse confirmLocked(Long userId, Long linkId) {
        requireWorkingDoctor(lock(userId));
        ProfessionalAccountEntity link = linkRepository.findByActiveUser(userId)
                .filter(active -> active.getLinkId().equals(linkId))
                .orElseThrow(() -> new NotFoundException("확인할 면허 요청이 없습니다."));
        requireRequested(link);
        link.confirm();
        linkRepository.saveAndFlush(link);
        audit(userId, "LICENSE_CONFIRM", link);
        return own(userId, link);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void approve(Long actorId, Long linkId) {
        ProfessionalAccountEntity link = lockLink(actorId, linkId);
        requireRequested(link);
        requireWorkingDoctor(userService.getUserById(link.getUserId()));
        if (link.getSelfConfirmedAt() == null) {
            throw new BusinessException("본인이 아직 확인하지 않았습니다. 의사가 내 정보에서 먼저 확인해야 합니다.");
        }
        licenseRepository.lockByProfessional(link.getProfessionalId()).forEach(license -> license.verify(actorId));
        link.approve(actorId);
        linkRepository.saveAndFlush(link);
        audit(actorId, "LICENSE_APPROVE", link);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void close(Long actorId, Long linkId, String reason) {
        ProfessionalAccountEntity link = lockLink(actorId, linkId);
        link.close(actorId, reason.trim());
        linkRepository.saveAndFlush(link);
        audit(actorId, "LICENSE_CLOSE", link);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void changeStatus(Long actorId, Long linkId, LicenseStatus status) {
        ProfessionalAccountEntity link = lockLink(actorId, linkId);
        if (link.getLinkStatus() != ProfessionalLinkStatus.APPROVED) {
            throw new BusinessException("승인된 면허만 상태를 바꿀 수 있습니다.");
        }
        List<MedicalLicenseEntity> licenses = licenseRepository.lockByProfessional(link.getProfessionalId());
        licenses.forEach(license -> license.changeStatus(status));
        licenseRepository.saveAllAndFlush(licenses);
        auditService.logAuditRequired(actorId, "LICENSE_STATUS", AUDIT_ENTITY, String.valueOf(linkId), null,
                "status=" + status, null, null);
    }

    private MedicalLicenseEntity register(Long actorId, LicenseRequest request) {
        MedicalProfessionalEntity professional = professionalRepository.saveAndFlush(MedicalProfessionalEntity.create(actorId));
        try {
            return licenseRepository.saveAndFlush(MedicalLicenseEntity.register(professional.getProfessionalId(),
                    request.licenseKind(), request.licenseNumber(), request.issuedOn()));
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("방금 다른 요청이 먼저 처리되었습니다. 다시 시도해 주세요.");
        }
    }

    private ProfessionalAccountEntity lockLink(Long actorId, Long linkId) {
        requireAdminMode();
        Long userId = linkRepository.findUserId(linkId).orElseThrow(ProfessionalLicenseService::notFound);
        if (userId.equals(actorId)) {
            throw new ForbiddenException("자기 면허는 직접 처리할 수 없습니다.");
        }
        userService.requireActiveAdmin(actorId);
        lock(userId);
        userService.getManageableUser(actorId, userId);
        return linkRepository.findByActiveUser(userId).filter(active -> active.getLinkId().equals(linkId))
                .orElseThrow(() -> new BusinessException("이미 끝난 면허 요청입니다."));
    }

    private UserEntity lock(Long userId) {
        userInstitutionRepository.lockMemberships(userId);
        UserEntity user = userRepository.findWithLockById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId));
        entityManager.refresh(user);
        return user;
    }

    private MedicalLicenseEntity license(ProfessionalAccountEntity link) {
        return licenseRepository.findByProfessionalIdInOrderByLicenseId(List.of(link.getProfessionalId())).get(0);
    }

    private LicenseLinkResponse own(Long userId, ProfessionalAccountEntity link) {
        UserEntity user = userService.getUserById(userId);
        return LicenseLinkResponse.of(link, license(link), user.getName(), user.getEmployeeNo(), true, null, null);
    }

    private void audit(Long actorId, String action, ProfessionalAccountEntity link) {
        auditService.logAuditRequired(actorId, action, AUDIT_ENTITY, String.valueOf(link.getLinkId()), null,
                "user=" + link.getUserId() + " status=" + link.getLinkStatus(), null, null);
    }

    private static void requireRequested(ProfessionalAccountEntity link) {
        if (link.getLinkStatus() != ProfessionalLinkStatus.REQUESTED) {
            throw new BusinessException("이미 승인된 면허입니다.");
        }
    }

    private static void requireWorkingDoctor(UserEntity user) {
        if (user.getRole() != RoleType.DOCTOR || !user.canLogin()) {
            throw new BusinessException("면허는 지금 근무하는 의사에게만 등록할 수 있습니다.");
        }
    }

    private static void requireAdminMode() {
        if (!TenantContext.isAdmin()) {
            throw new ForbiddenException("면허 확인은 시스템 관리자만 할 수 있습니다.");
        }
    }

    private static boolean samePerson(UserEntity one, UserEntity other) {
        return Objects.equals(one.getName(), other.getName()) && one.getBirth() != null && other.getBirth() != null
                && one.getBirth().toLocalDate().equals(other.getBirth().toLocalDate());
    }

    private static NotFoundException notFound() {
        return new NotFoundException("면허 요청을 찾을 수 없습니다.");
    }
}
