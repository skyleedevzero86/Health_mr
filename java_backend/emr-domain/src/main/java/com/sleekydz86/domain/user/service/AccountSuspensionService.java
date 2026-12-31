package com.sleekydz86.domain.user.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.auth.service.PasswordRecheckService;
import com.sleekydz86.domain.auth.service.RefreshTokenService;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.dto.AccountSuspensionResponse;
import com.sleekydz86.domain.user.entity.AccountSuspensionEntity;
import com.sleekydz86.domain.user.entity.EmploymentHistoryEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.AccountSuspensionRepository;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.SuspensionEnd;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.type.SuspensionScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class AccountSuspensionService {

    private static final String RETIRED_HERE = "이 병원만 퇴직 처리";
    private static final int MAX_INSTITUTIONS = 3;

    private final AccountSuspensionRepository suspensionRepository;
    private final UserService userService;
    private final UserRepository userRepository;
    private final UserInstitutionRepository userInstitutionRepository;
    private final InstitutionRepository institutionRepository;
    private final EmploymentHistoryRepository employmentHistoryRepository;
    private final PasswordRecheckService passwordRecheckService;
    private final RefreshTokenService refreshTokenService;
    private final TokenBlacklistService tokenBlacklistService;
    private final OperationPermissionGate permissions;
    private final AuditService auditService;
    private final ObjectProvider<StaffLeaveListener> leaveListeners;

    @Transactional(readOnly = true)
    public Page<AccountSuspensionResponse> list(Long actorId, boolean activeOnly, Pageable pageable) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        Page<AccountSuspensionEntity> found = suspensionRepository.findList(
                TenantContext.requireTenantId(), activeOnly, TenantContext.isAdmin(), pageable);
        List<Long> ids = found.stream()
                .flatMap(s -> Stream.of(s.getUserId(), s.getSuspendedBy(), s.getEndedBy()))
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, UserEntity> users = userRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(UserEntity::getId, user -> user));
        return found.map(s -> AccountSuspensionResponse.of(s, users.get(s.getUserId()),
                nameOf(users.get(s.getSuspendedBy())), nameOf(users.get(s.getEndedBy()))));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void suspend(Long actorId, Long userId, SuspensionReason reason, String note) {
        if (reason == SuspensionReason.WITHDRAWAL) {
            throw new BusinessException("본인 탈퇴는 직원 본인만 할 수 있습니다.");
        }
        if (userId.equals(actorId)) {
            throw new BusinessException("자기 계정은 직접 정지하거나 삭제할 수 없습니다.");
        }
        userService.requireAnotherAdmin(actorId, userId);
        lock(userId);
        UserEntity user = userService.getManageableUser(actorId, userId);
        stop(actorId, user, reason, note, "DEACTIVATE");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void retire(Long actorId, Long userId) {
        userService.requireAnotherAdmin(actorId, userId);
        lock(userId);
        String institution = TenantContext.requireTenantId();
        Optional<AccountSuspensionEntity> suspended = activeHere(institution, userId);
        UserEntity user = manageable(actorId, userId, suspended.isPresent());
        if (!user.isAdmin() && user.getAccountStatus() != AccountStatus.RETIRED
                && staysElsewhere(userId, institution)) {
            suspended.ifPresentOrElse(suspension -> leaveSuspended(actorId, user, suspension),
                    () -> stop(actorId, user, SuspensionReason.TRANSFER, RETIRED_HERE, "RETIRE_INSTITUTION"));
            return;
        }
        userService.retireLocked(actorId, user);
    }

    private void leaveSuspended(Long actorId, UserEntity user, AccountSuspensionEntity suspension) {
        Map<String, Object> before = snapshot(user, suspension);
        if (!suspension.getReason().leavesInstitution()) {
            suspension.explain(SuspensionReason.TRANSFER, suspension.getNote() == null ? RETIRED_HERE : suspension.getNote());
        }
        revokePermissions(actorId, suspension);
        audit(actorId, "RETIRE_INSTITUTION", user, before, suspension);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdraw(Long userId, String password) {
        UserEntity user = lock(userId);
        if (user.isAdmin() || TenantContext.isAdmin()) {
            throw new ForbiddenException("시스템 관리자 계정은 탈퇴할 수 없습니다. 다른 시스템 관리자에게 정지를 요청해 주세요.");
        }
        passwordRecheckService.require(userId, password);
        stop(userId, user, SuspensionReason.WITHDRAWAL, null, "WITHDRAW");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void explain(Long actorId, Long suspensionId, SuspensionReason reason, String note) {
        String institution = TenantContext.requireTenantId();
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        Long userId = suspensionRepository.findUserId(suspensionId, institution)
                .orElseThrow(() -> new NotFoundException("정지 기록을 찾을 수 없습니다."));
        lock(userId);
        AccountSuspensionEntity suspension = activeHere(institution, userId)
                .filter(active -> active.getSuspensionId().equals(suspensionId))
                .orElseThrow(() -> new BusinessException("이미 끝난 정지 기록은 고칠 수 없습니다."));
        UserEntity user = manageable(actorId, userId, true);
        requireCorrectable(suspension.getReason(), reason);
        Map<String, Object> before = snapshot(user, suspension);
        suspension.explain(reason, note);
        revokePermissions(actorId, suspension);
        audit(actorId, "SUSPENSION_REASON", user, before, suspension);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void restore(Long actorId, Long userId, String employeeNo) {
        if (!TenantContext.isAdmin()) {
            throw new ForbiddenException("정지한 계정은 시스템 관리자만 다시 사용하게 할 수 있습니다.");
        }
        if (userId.equals(actorId)) {
            throw new BusinessException("자기 계정은 직접 복귀시킬 수 없습니다.");
        }
        String institution = TenantContext.requireTenantId();
        userService.requireActiveAdmin(actorId);
        lock(userId);
        AccountSuspensionEntity suspension = activeHere(institution, userId).orElse(null);
        UserEntity user = manageable(actorId, userId, suspension != null);
        Map<String, Object> before = snapshot(user, suspension);
        AccountStatus previous = user.getAccountStatus();
        boolean waiting = previous == AccountStatus.WAITING_APPROVAL;
        boolean releaseOnly = waiting || previous == AccountStatus.RETIRED && suspension != null;
        if (waiting && suspension == null) {
            throw new BusinessException("승인 대기 중인 직원은 먼저 승인해 주세요.");
        }
        String issued = employeeNo == null || employeeNo.isBlank() ? null : employeeNo.trim();
        boolean needsNew = suspension != null && AccountSuspensionResponse.needsNewEmployeeNo(suspension, user);
        if (needsNew && issued == null) {
            throw new BusinessException("새 사원번호를 입력해 주세요. 이직하거나 탈퇴한 직원은 예전 사원번호를 다시 쓸 수 없습니다.");
        }
        if (!needsNew && issued != null) {
            throw new BusinessException("이 직원은 쓰던 사원번호를 그대로 씁니다. 새 사원번호를 비워 주세요.");
        }

        boolean keptElsewhere = previous == AccountStatus.SUSPENDED && keepOtherSuspensions(actorId, user, institution);
        if (!releaseOnly && (keptElsewhere || suspension != null && suspension.getScope() == SuspensionScope.INSTITUTION)) {
            restoreMembership(user, institution, suspension != null && suspension.isWasPrimary());
        }
        if (!releaseOnly) {
            if (user.getRole() == RoleType.WAIT || previous == AccountStatus.SUSPENDED && belongsNowhere(user)) {
                user.returnToApproval();
            } else {
                user.activate();
            }
        }
        if (needsNew) {
            reissue(user, institution, issued, suspension.getSuspendedAt());
        } else if (previous != AccountStatus.RETIRED) {
            changeHistoryStatus(user, institution, user.getAccountStatus());
        }
        if (suspension != null) {
            suspension.end(SuspensionEnd.RETURNED, actorId, issued);
        }
        userRepository.saveAndFlush(user);
        audit(actorId, "ACTIVATE", user, before, suspension);
    }

    private void stop(Long actorId, UserEntity user, SuspensionReason reason, String note, String action) {
        String institution = TenantContext.requireTenantId();
        Long userId = user.getId();
        if (user.getAccountStatus() == AccountStatus.RETIRED) {
            throw new BusinessException("이미 퇴직 처리된 계정입니다.");
        }
        if (activeHere(institution, userId).isPresent()) {
            throw new BusinessException("이미 정지된 직원입니다. 정지 관리에서 사유를 고쳐 주세요.");
        }
        Map<String, Object> before = snapshot(user, null);
        Optional<UserInstitution> membership = userInstitutionRepository.findByUserIdAndInstitutionCode(userId, institution);
        boolean wasPrimary = membership.map(UserInstitution::isPrimary).orElse(false);
        SuspensionScope scope = !user.isAdmin() && worksElsewhere(userId, institution)
                ? SuspensionScope.INSTITUTION : SuspensionScope.ACCOUNT;
        if (scope == SuspensionScope.INSTITUTION) {
            UserInstitution here = membership
                    .orElseThrow(() -> new BusinessException("지금 이 병원에 소속되어 있지 않은 직원입니다."));
            userInstitutionRepository.delete(here);
        } else {
            user.suspend();
        }
        changeHistoryStatus(user, institution, AccountStatus.SUSPENDED);
        AccountSuspensionEntity suspension = suspensionRepository.save(
                AccountSuspensionEntity.start(institution, user, reason, note, scope, wasPrimary, actorId));
        revokePermissions(actorId, suspension);
        audit(actorId, action, user, before, suspension);
        userRepository.saveAndFlush(user);
        refreshTokenService.deleteAfterCommit(userId);
        tokenBlacklistService.revokeUserTokens(userId);
    }

    private static void requireCorrectable(SuspensionReason before, SuspensionReason after) {
        if (before == after) {
            return;
        }
        if (after == SuspensionReason.WITHDRAWAL) {
            throw new BusinessException("본인 탈퇴는 직원 본인만 할 수 있습니다.");
        }
        if (before == SuspensionReason.WITHDRAWAL && after != SuspensionReason.TRANSFER) {
            throw new BusinessException("본인이 탈퇴한 기록은 타 병원 이직으로만 바꿀 수 있습니다.");
        }
        if (before == SuspensionReason.TRANSFER && !TenantContext.isAdmin()) {
            throw new ForbiddenException("타 병원 이직으로 정한 사유는 시스템 관리자만 바꿀 수 있습니다.");
        }
    }

    private UserEntity lock(Long userId) {
        userInstitutionRepository.lockMemberships(userId);
        return userRepository.findWithLockById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId));
    }

    private UserEntity manageable(Long actorId, Long userId, boolean suspendedHere) {
        return suspendedHere && TenantContext.isAdmin()
                ? userService.getUserById(userId) : userService.getManageableUser(actorId, userId);
    }

    private Optional<AccountSuspensionEntity> activeHere(String institution, Long userId) {
        return suspensionRepository.findByActiveOwner(AccountSuspensionEntity.ownerKey(institution, userId));
    }

    private boolean worksElsewhere(Long userId, String institution) {
        return userInstitutionRepository.findActiveInstitutionCodesByUserId(userId).stream()
                .anyMatch(code -> !institution.equals(code));
    }

    private boolean belongsNowhere(UserEntity user) {
        return !user.isAdmin() && userInstitutionRepository.findActiveInstitutionCodesByUserId(user.getId()).isEmpty();
    }

    private boolean staysElsewhere(Long userId, String institution) {
        List<AccountSuspensionEntity> others = suspensionRepository.findByUserIdAndActiveOwnerIsNotNull(userId).stream()
                .filter(other -> !institution.equals(other.getInttCd()))
                .toList();
        if (others.stream().anyMatch(other -> !other.getReason().leavesInstitution())) {
            return true;
        }
        Set<String> left = others.stream().map(AccountSuspensionEntity::getInttCd).collect(Collectors.toSet());
        return userInstitutionRepository.findActiveInstitutionCodesByUserId(userId).stream()
                .anyMatch(code -> !institution.equals(code) && !left.contains(code));
    }

    private boolean keepOtherSuspensions(Long actorId, UserEntity user, String institution) {
        boolean kept = false;
        for (AccountSuspensionEntity other : suspensionRepository.findByUserIdAndActiveOwnerIsNotNull(user.getId())) {
            if (other.getInttCd().equals(institution) || other.getScope() != SuspensionScope.ACCOUNT) {
                continue;
            }
            Map<String, Object> before = snapshot(user, other);
            if (user.isAdmin()) {
                other.end(SuspensionEnd.RETURNED, actorId, null);
                audit(actorId, "SUSPENSION_SCOPE", user, before, other);
                continue;
            }
            Optional<UserInstitution> membership =
                    userInstitutionRepository.findByUserIdAndInstitutionCode(user.getId(), other.getInttCd());
            other.limitToInstitution(membership.map(UserInstitution::isPrimary).orElse(false));
            membership.ifPresent(userInstitutionRepository::delete);
            audit(actorId, "SUSPENSION_SCOPE", user, before, other);
            kept = true;
        }
        return kept;
    }

    private void restoreMembership(UserEntity user, String institutionCode, boolean wasPrimary) {
        if (userInstitutionRepository.findByUserIdAndInstitutionCode(user.getId(), institutionCode).isPresent()) {
            return;
        }
        InstitutionEntity institution = institutionRepository.findActiveByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("존재하지 않거나 비활성화된 기관입니다."));
        if (userInstitutionRepository.countByUserId(user.getId()) >= MAX_INSTITUTIONS) {
            throw new BusinessException("이미 병원 세 곳에 소속되어 있어 이 병원으로 복귀시킬 수 없습니다. 병원은 세 곳까지만 다닐 수 있습니다.");
        }
        boolean primary = wasPrimary && userInstitutionRepository.findPrimaryByUserId(user.getId()).isEmpty();
        userInstitutionRepository.save(UserInstitution.builder().user(user).institution(institution).isPrimary(primary).build());
    }

    private void reissue(UserEntity user, String institution, String employeeNo, LocalDateTime leftAt) {
        if (userRepository.existsByInttCdAndEmployeeNo(institution, employeeNo)
                || employmentHistoryRepository.existsByInttCdAndEmployeeNo(institution, employeeNo)) {
            throw new DuplicateException("이미 쓰고 있거나 예전에 쓴 사원번호입니다. 다른 번호를 넣어 주세요.");
        }
        int sequence = employmentHistoryRepository.findMaxTenureSequenceByUserId(user.getId());
        EmploymentHistoryEntity last = employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(user.getId())
                .filter(history -> Objects.equals(history.getEmployeeNo(), user.getEmployeeNo())
                        && institution.equals(history.getInttCd()))
                .orElse(null);
        if (last == null && user.getEmployeeNo() != null && !user.getEmployeeNo().isBlank()) {
            last = history(user, institution, ++sequence, "정지 전 근무");
        }
        if (last != null) {
            last.recordRetirement(leftAt, "정지 뒤 새 사원번호 발급");
            employmentHistoryRepository.save(last);
        }
        user.reissueEmployeeNo(employeeNo);
        employmentHistoryRepository.save(history(user, institution, sequence + 1, "복귀하며 새 사원번호 발급"));
    }

    private static EmploymentHistoryEntity history(UserEntity user, String institution, int sequence, String memo) {
        return EmploymentHistoryEntity.builder()
                .user(user)
                .tenureSequence(sequence)
                .employeeNo(user.getEmployeeNo())
                .inttCd(institution)
                .department(user.getDepartment())
                .role(user.getRole())
                .employmentStatus(user.getAccountStatus())
                .hireDate(user.getHireDate())
                .memo(memo)
                .build();
    }

    private void changeHistoryStatus(UserEntity user, String institution, AccountStatus status) {
        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(user.getId())
                .filter(history -> institution.equals(history.getInttCd()))
                .filter(history -> history.getEmploymentStatus() != AccountStatus.RETIRED)
                .ifPresent(history -> history.updateStatus(status));
    }

    private void revokePermissions(Long actorId, AccountSuspensionEntity suspension) {
        if (suspension.getReason().leavesInstitution()) {
            permissions.revokeIn(actorId, suspension.getUserId(), suspension.getInttCd(), "정지 처리");
            leaveListeners.forEach(listener ->
                    listener.left(actorId, suspension.getUserId(), suspension.getInttCd(), "정지 처리"));
        }
    }

    private void audit(Long actorId, String action, UserEntity user, Map<String, Object> before, AccountSuspensionEntity suspension) {
        Map<String, Object> after = snapshot(user, suspension);
        after.put("institution", TenantContext.requireTenantId());
        auditService.logAuditRequired(actorId, action, "User", String.valueOf(user.getId()), before, after, null, null);
    }

    private static Map<String, Object> snapshot(UserEntity user, AccountSuspensionEntity suspension) {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("role", user.getRole());
        snapshot.put("accountStatus", user.getAccountStatus());
        snapshot.put("employeeNo", user.getEmployeeNo());
        if (suspension != null) {
            snapshot.put("suspensionReason", suspension.getReason());
            snapshot.put("suspensionScope", suspension.getScope());
            snapshot.put("suspensionActive", suspension.isActive());
            snapshot.put("suspensionInstitution", suspension.getInttCd());
        }
        return snapshot;
    }

    private static String nameOf(UserEntity user) {
        return user == null ? null : user.getName();
    }
}
