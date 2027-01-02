package com.sleekydz86.domain.user.service;

import java.util.HashMap;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.domain.auth.service.RefreshTokenService;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.core.audit.service.AuditService;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.dto.EmploymentHistoryResponse;
import com.sleekydz86.domain.user.dto.MyProfileResponse;
import com.sleekydz86.domain.user.dto.UserCreateRequest;
import com.sleekydz86.domain.user.dto.UserUpdateRequest;
import com.sleekydz86.domain.user.dto.UserRehireRequest;
import com.sleekydz86.domain.user.dto.WaitApprovedRequest;
import com.sleekydz86.domain.user.entity.EmploymentHistoryEntity;
import com.sleekydz86.domain.user.entity.AccountSuspensionEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.AccountSuspensionRepository;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.SuspensionScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService implements BaseService<UserEntity, Long> {

    private static final String NOT_OUR_DEPARTMENT = "우리 병원에서 쓰는 부서만 고를 수 있습니다. 우리 병원 부서에서 먼저 켜 주세요.";

    private final UserRepository userRepository;
    private final UserInstitutionRepository userInstitutionRepository;
    private final DepartmentRepository departmentRepository;
    private final InstitutionRepository institutionRepository;
    private final InstitutionService institutionService;
    private final PasswordEncoder passwordEncoder;
    private final EventPublisher eventPublisher;
    private final RefreshTokenService refreshTokenService;
    private final TokenBlacklistService tokenBlacklistService;
    private final EmploymentHistoryRepository employmentHistoryRepository;
    private final AccountSuspensionRepository suspensionRepository;
    private final AuditService auditService;
    private final EmailOwnershipService emailOwnershipService;
    private final com.sleekydz86.domain.department.service.InstitutionDepartmentService institutionDepartmentService;
    private final OperationPermissionGate permissions;
    private final ObjectProvider<StaffLeaveListener> leaveListeners;

    public UserEntity getUserById(Long userId) {
        return validateExists(userRepository, userId, "사용자를 찾을 수 없습니다. ID: " + userId);
    }

    public MyProfileResponse getMyProfile(Long userId) {
        UserEntity user = getUserById(userId);
        String institution = TenantContext.getTenantId();
        boolean worksElsewhere = !user.isAdmin() && userInstitutionRepository.findActiveInstitutionCodesByUserId(userId).stream()
                .anyMatch(code -> !code.equals(institution));
        return MyProfileResponse.of(user, worksElsewhere, emailOwnershipService.needsConfirmation(user));
    }

    public UserEntity getUserInInstitution(Long userId) {
        TenantContext.requireTenantId();
        if (TenantContext.isAdmin()) {
            UserEntity user = getUserById(userId);
            if (user.isAdmin() || isHomeInstitution(user)) {
                return user;
            }
        }
        return getMemberOfCurrentInstitution(userId);
    }

    @Transactional
    public UserEntity readUserInInstitution(Long actorId, Long userId) {
        UserEntity user = getUserInInstitution(userId);
        auditService.logRead(actorId, "User", String.valueOf(userId), null);
        return user;
    }

    public UserEntity getMemberOfCurrentInstitution(Long userId) {
        String institution = TenantContext.requireTenantId();
        UserEntity user = getUserById(userId);
        if (userInstitutionRepository.findByUserIdAndInstitutionCode(userId, institution).isEmpty()) {
            throw new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId);
        }
        return user;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockActiveMember(Long userId) {
        return !userInstitutionRepository.lockMembership(userId, TenantContext.requireTenantId()).isEmpty()
                && userRepository.findActiveForShare(userId).isPresent();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActiveMember(Long userId) {
        if (!lockActiveMember(userId)) {
            throw new BusinessException("정지되었거나 승인되지 않았거나 이 병원 소속이 아닌 직원은 담당의로 지정할 수 없습니다. 다른 의사를 골라 주세요.");
        }
    }

    public List<UserEntity> getUsersByRoleInInstitution(RoleType role) {
        return userRepository.findActiveByInstitution(TenantContext.requireTenantId()).stream()
                .filter(u -> u.getRole() == role)
                .toList();
    }

    public List<UserEntity> getUsersByDepartmentInInstitution(Long departmentId) {
        return userRepository.findActiveByInstitution(TenantContext.requireTenantId()).stream()
                .filter(u -> u.getDepartment() != null && departmentId.equals(u.getDepartment().getId()))
                .toList();
    }

    public UserEntity getUserByLoginId(String loginId) {
        return userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다. LoginId: " + loginId));
    }

    public UserEntity getUserByLoginId(com.sleekydz86.domain.common.valueobject.LoginId loginId) {
        return getUserByLoginId(loginId.getValue());
    }

    public Page<UserEntity> getAllUsers(Long actorId, Pageable pageable) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        return userRepository.findManageable(TenantContext.requireTenantId(), TenantContext.isAdmin(), StablePage.of(pageable, UserEntity.class, "id"));
    }

    public List<UserEntity> getUsersByDepartment(Long departmentId) {
        return userRepository.findByDepartmentId(departmentId);
    }

    public List<UserEntity> getUsersByRole(RoleType role) {
        return userRepository.findAllByRole(role);
    }

    public List<UserEntity> getUsersToBeApproved(Long actorId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        return userRepository.findAllByAccountStatusAndInttCd(
                AccountStatus.WAITING_APPROVAL, TenantContext.requireTenantId());
    }

    @Transactional
    public UserEntity createUser(Long actorId, UserCreateRequest request) {
        String institution = TenantContext.requireTenantId();
        if (request.getInttCd() != null && !request.getInttCd().isBlank()
                && !institution.equals(request.getInttCd().trim())) {
            throw new BusinessException("선택한 병원의 직원만 등록할 수 있습니다.");
        }
        if (request.getRole() != null && request.getRole() != RoleType.WAIT) {
            throw new BusinessException("직원은 승인 대기로만 등록할 수 있습니다. 역할은 승인할 때 정해 주세요.");
        }

        validateNotDuplicate(userRepository.existsByLoginId(request.getLoginId()),
                "이미 사용 중인 계정입니다.");
        String employeeNo = request.getEmployeeNo().trim();
        boolean duplicateEmployeeNo = userRepository.existsByInttCdAndEmployeeNo(institution, employeeNo)
                || employmentHistoryRepository.existsByInttCdAndEmployeeNo(institution, employeeNo);
        validateNotDuplicate(duplicateEmployeeNo, "이미 등록된 사원번호입니다.");
        if (request.getEmail() != null) {
            validateNotDuplicate(userRepository.existsByEmail(request.getEmail()),
                    "이미 사용 중인 이메일입니다.");
        }

        if (!institutionService.existsActiveByCode(institution)) {
            throw new NotFoundException("존재하지 않거나 비활성화된 기관입니다.");
        }

        DepartmentEntity department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new NotFoundException("부서가 존재하지 않습니다."));
        institutionDepartmentService.requireActive(institution, department.getId(), NOT_OUR_DEPARTMENT);

        UserEntity.UserEntityBuilder builder = request.toEntityBuilder(department);
        UserEntity user = builder
                .password(Password.fromPlainText(request.getPassword(), passwordEncoder))
                .inttCd(institution)
                .build();

        UserEntity savedUser = userRepository.save(user);

        if (savedUser.getEmployeeNo() != null && !savedUser.getEmployeeNo().isBlank()) {
            EmploymentHistoryEntity initialHistory = EmploymentHistoryEntity.builder()
                    .user(savedUser)
                    .tenureSequence(1)
                    .employeeNo(savedUser.getEmployeeNo())
                    .inttCd(savedUser.getInttCd())
                    .department(department)
                    .role(savedUser.getRole())
                    .employmentStatus(savedUser.getAccountStatus())
                    .hireDate(savedUser.getHireDate())
                    .memo("신규 등록 (1회차)")
                    .build();
            employmentHistoryRepository.save(initialHistory);
        }

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserCreatedEvent(
                savedUser.getId(),
                savedUser.getLoginIdValue(),
                savedUser.getRole().name()
        ));
        recordChange(actorId, "CREATE", savedUser, Map.of());

        return savedUser;
    }

    @Transactional
    public UserEntity updateUser(Long actorId, Long userId, UserUpdateRequest request) {
        boolean self = userId.equals(actorId);
        UserEntity user = self ? getUserById(userId) : getManageableUser(actorId, userId);
        com.sleekydz86.domain.common.valueobject.Email newEmail = request.getEmailValueObject();
        com.sleekydz86.domain.common.valueobject.Email previousEmail = user.getEmail();
        boolean emailChanged = newEmail != null && !newEmail.equals(user.getEmail());
        boolean emailConfirmed = self && newEmail != null && (emailChanged || request.getEmailCode() != null);

        if (emailChanged) {
            validateNotDuplicate(userRepository.existsByEmail(newEmail.getValue()), "이미 사용 중인 이메일입니다.");
        }
        if (emailConfirmed) {
            emailOwnershipService.requireOwner(userId, newEmail, request.getCurrentPassword(), request.getEmailCode());
        }

        user.updateProfile(
                request.getName(),
                request.getGender(),
                request.getAddress()
        );

        if (emailChanged) {
            user.changeEmail(newEmail);
        }

        if (request.getTelNum() != null) {
            PhoneNumber newPhoneNumber = request.getTelNumValueObject();
            user.changePhoneNumber(newPhoneNumber);
        }

        UserEntity saved = userRepository.save(user);
        if (!self) {
            recordChange(actorId, "UPDATE", saved, Map.of());
        }
        if (emailChanged || emailConfirmed) {
            userRepository.flush();
        }
        if (emailChanged) {
            emailOwnershipService.notifyPrevious(previousEmail);
        }
        if (emailConfirmed) {
            emailOwnershipService.recordVerified(saved, newEmail);
        } else if (emailChanged) {
            emailOwnershipService.recordChangedByAdmin(actorId, saved);
        }
        return saved;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserEntity changeDepartment(Long actorId, Long userId, Long departmentId) {
        lockAccount(userId);
        UserEntity user = getManageableUser(actorId, userId);
        DepartmentEntity department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new NotFoundException("부서를 찾을 수 없습니다."));
        if (user.getDepartment() == null || !departmentId.equals(user.getDepartment().getId())) {
            Set<String> institutions = new TreeSet<>(userInstitutionRepository.findActiveInstitutionCodesByUserId(userId));
            institutions.add(TenantContext.requireTenantId());
            requireActiveIn(institutions, departmentId);
        }
        Map<String, Object> before = departmentSnapshot(user.getDepartment());
        user.changeDepartment(department);
        UserEntity saved = userRepository.save(user);
        auditService.logAuditRequired(actorId, "UPDATE", "UserDepartment", String.valueOf(userId),
                before, departmentSnapshot(department), null, null);
        return saved;
    }

    private void lockAccount(Long userId) {
        userInstitutionRepository.lockMemberships(userId);
        userRepository.findWithLockById(userId);
    }

    private Map<String, Object> departmentSnapshot(DepartmentEntity department) {
        return department == null ? Map.of() : Map.of("departmentId", department.getId());
    }

    @Transactional
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        UserEntity user = getUserById(userId);

        if (!user.verifyPassword(oldPassword, passwordEncoder)) {
            throw new BusinessException("기존 비밀번호가 일치하지 않습니다.");
        }

        user.changePassword(newPassword, passwordEncoder);
        userRepository.save(user);
        revokeTokens(userId);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserPasswordChangedEvent(
                user.getId(),
                user.getLoginIdValue()
        ));
    }

    @Transactional
    public void resetPassword(Long actorId, Long userId, String newPassword) {
        UserEntity user = getManageableUser(actorId, userId);
        Map<String, Object> before = accountSnapshot(user);
        user.changePassword(newPassword, passwordEncoder);
        userRepository.save(user);
        revokeTokens(userId);
        recordChange(actorId, "PASSWORD_RESET", user, before);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void retireUser(Long actorId, Long userId) {
        requireAnotherAdmin(actorId, userId);
        userInstitutionRepository.lockMemberships(userId);
        userRepository.findWithLockById(userId);
        retireLocked(actorId, getManageableUser(actorId, userId));
    }

    @Transactional
    void retireLocked(Long actorId, UserEntity user) {
        Long userId = user.getId();
        Map<String, Object> before = accountSnapshot(user);
        user.retire();
        userRepository.save(user);

        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    if (history.getEmploymentStatus() != AccountStatus.RETIRED) {
                        history.recordRetirement(LocalDateTime.now(), "퇴직 처리");
                        employmentHistoryRepository.save(history);
                    }
                });

        refreshTokenService.deleteAfterCommit(userId);
        revokeTokens(userId);
        recordChange(actorId, "RETIRE", user, before);
        permissions.revokeAll(actorId, userId, "퇴직 처리");
        leaveListeners.forEach(listener -> listener.leftAll(actorId, userId, "퇴직 처리"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserEntity requestRehire(Long actorId, Long userId, UserRehireRequest request) {
        String selected = TenantContext.requireTenantId();
        if (!selected.equals(request.getInttCd().trim())) {
            throw new BusinessException("선택한 병원으로만 재입사 처리할 수 있습니다.");
        }
        lockAccount(userId);
        UserEntity user = getUserById(userId);
        if (user.isAdmin() && !TenantContext.isAdmin()) {
            throw new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId);
        }
        Map<String, Object> before = accountSnapshot(user);
        if (user.getAccountStatus() != AccountStatus.RETIRED) {
            throw new IllegalStateException("퇴직 계정만 재입사 처리할 수 있습니다.");
        }

        String institutionCode = request.getInttCd().trim();
        String employeeNo = request.getEmployeeNo().trim();
        if (!institutionService.existsActiveByCode(institutionCode)) {
            throw new NotFoundException("존재하지 않거나 비활성화된 기관입니다.");
        }
        DepartmentEntity department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new NotFoundException("부서가 존재하지 않습니다."));

        boolean usedNumber = userRepository.existsByInttCdAndEmployeeNo(institutionCode, employeeNo)
                || employmentHistoryRepository.existsByInttCdAndEmployeeNo(institutionCode, employeeNo);
        validateNotDuplicate(usedNumber, "해당 기관에서 쓰고 있거나 예전에 쓴 사원번호입니다.");
        institutionDepartmentService.requireActive(institutionCode, department.getId(), NOT_OUR_DEPARTMENT);

        keepOldEmployeeNo(user);
        userInstitutionRepository.deleteByUserId(userId);
        refreshTokenService.deleteAfterCommit(userId);
        revokeTokens(userId);

        user.requestRehire(employeeNo, institutionCode, department, request.getHireDate().atStartOfDay());
        UserEntity savedUser = userRepository.save(user);

        int nextSeq = employmentHistoryRepository.findMaxTenureSequenceByUserId(userId) + 1;
        EmploymentHistoryEntity newHistory = EmploymentHistoryEntity.builder()
                .user(savedUser)
                .tenureSequence(nextSeq)
                .employeeNo(employeeNo)
                .inttCd(institutionCode)
                .department(department)
                .role(savedUser.getRole())
                .employmentStatus(savedUser.getAccountStatus())
                .hireDate(savedUser.getHireDate())
                .memo("재입사 신청 (" + nextSeq + "회차)")
                .build();
        employmentHistoryRepository.save(newHistory);
        recordChange(actorId, "REHIRE", savedUser, before);
        permissions.revokeAll(actorId, userId, "재입사 처리");
        leaveListeners.forEach(listener -> listener.leftAll(actorId, userId, "재입사 처리"));

        return savedUser;
    }

    private void keepOldEmployeeNo(UserEntity user) {
        if (user.getEmployeeNo() == null || user.getEmployeeNo().isBlank() || user.getInttCd() == null || user.getInttCd().isBlank()
                || employmentHistoryRepository.existsByInttCdAndEmployeeNo(user.getInttCd(), user.getEmployeeNo())) {
            return;
        }
        employmentHistoryRepository.saveAndFlush(EmploymentHistoryEntity.builder()
                .user(user)
                .tenureSequence(employmentHistoryRepository.findMaxTenureSequenceByUserId(user.getId()) + 1)
                .employeeNo(user.getEmployeeNo())
                .inttCd(user.getInttCd())
                .department(user.getDepartment())
                .role(user.getRole())
                .employmentStatus(AccountStatus.RETIRED)
                .hireDate(user.getHireDate())
                .memo("재입사 전 근무")
                .build());
    }

    @Transactional
    public void changeUserRole(Long actorId, Long userId, RoleType roleType) {
        lockAccount(userId);
        UserEntity user = getManageableUser(actorId, userId);
        if (roleType == RoleType.ADMIN) {
            requireNoSuspension(suspendedInstitutions(userId));
        }
        Map<String, Object> before = accountSnapshot(user);
        user.changeRole(roleType, eventPublisher);
        userRepository.save(user);
        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    history.updateRole(roleType);
                    employmentHistoryRepository.save(history);
                });
        revokeTokens(userId);
        recordChange(actorId, "ROLE_CHANGE", user, before);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void approveUserWithInstitutions(Long actorId, WaitApprovedRequest request) {
        lockAccount(request.getUserId());
        UserEntity user = getManageableUser(actorId, request.getUserId());
        Map<String, Object> before = accountSnapshot(user);

        if (!user.isWaitingApproval()) {
            throw new BusinessException("승인 대기 중인 직원만 승인할 수 있습니다. 목록을 새로 고쳐 확인해 주세요.");
        }
        boolean hasInstitution = request.getInstitutionCodes() != null && !request.getInstitutionCodes().isEmpty();
        if (!TenantContext.isAdmin()) {
            requireLocalApproval(request);
        }
        if (!hasInstitution && request.getRole() != RoleType.ADMIN) {
            throw new BusinessException("소속 병원을 하나 이상 선택해 주세요. 병원 없이 승인할 수 있는 역할은 시스템 관리자뿐입니다.");
        }
        if (user.getDepartment() == null && request.getRole() != RoleType.ADMIN) {
            throw new BusinessException("부서가 정해지지 않은 직원은 승인할 수 없습니다. 부서를 먼저 정해 주세요.");
        }
        Set<String> suspended = suspendedInstitutions(user.getId());
        requireNotSuspendedThere(suspended, request);
        requireApprovedDepartment(user, hasInstitution ? request.getInstitutionCodes() : List.of());
        user.approve(request.getRole(), eventPublisher);
        limitSuspensions(actorId, user.getId());

        if (hasInstitution) {

            if (request.getInstitutionCodes().size() > 3) {
                throw new IllegalArgumentException("병원은 최대 3개까지 지정할 수 있습니다.");
            }

            userInstitutionRepository.deleteByUserId(user.getId());

            String primaryCode = request.getPrimaryInstitutionCode();
            boolean hasPrimary = false;

            for (String institutionCode : request.getInstitutionCodes()) {

                InstitutionEntity institution = institutionRepository.findActiveByInstitutionCode(institutionCode)
                        .orElseThrow(() -> new NotFoundException("존재하지 않거나 비활성화된 기관입니다: " + institutionCode));

                boolean isPrimary = primaryCode != null && primaryCode.equals(institutionCode) && !hasPrimary;
                if (isPrimary) {
                    hasPrimary = true;
                }

                UserInstitution userInstitution = UserInstitution.builder()
                        .user(user)
                        .institution(institution)
                        .isPrimary(isPrimary)
                        .build();

                userInstitutionRepository.save(userInstitution);
            }
        }

        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(user.getId())
                .filter(history -> history.getInttCd() == null || !suspended.contains(history.getInttCd()))
                .ifPresent(history -> {
                    history.updateRole(request.getRole());
                    history.updateStatus(AccountStatus.ACTIVE);
                    employmentHistoryRepository.save(history);
                });

        userRepository.save(user);
        recordChange(actorId, "APPROVE", user, before);
    }

    public List<EmploymentHistoryResponse> getEmploymentHistories(Long userId) {
        String institution = TenantContext.requireTenantId();
        getUserInInstitution(userId);
        return employmentHistoryRepository.findByUser_IdOrderByTenureSequenceDesc(userId).stream()
                .filter(history -> institution.equals(history.getInttCd()))
                .map(EmploymentHistoryResponse::from)
                .toList();
    }

    void requireAnotherAdmin(Long actorId, Long userId) {
        if (!TenantContext.isAdmin()) {
            return;
        }
        if (userId.equals(actorId)) {
            throw new BusinessException("자기 계정은 직접 정지하거나 퇴직 처리하거나 삭제할 수 없습니다.");
        }
        List<Long> admins = userRepository.findAdminIds();
        if (!admins.contains(userId)) {
            return;
        }
        List<Long> active = lockActive(admins);
        if (active.stream().allMatch(userId::equals)) {
            throw new BusinessException("마지막 시스템 관리자는 정지하거나 퇴직 처리할 수 없습니다.");
        }
        if (!active.contains(actorId)) {
            throw notActiveAdmin();
        }
    }

    void requireActiveAdmin(Long actorId) {
        if (!lockActive(userRepository.findAdminIds()).contains(actorId)) {
            throw notActiveAdmin();
        }
    }

    private List<Long> lockActive(List<Long> admins) {
        return admins.stream().filter(id -> userRepository.lockActiveAdmin(id).isPresent()).toList();
    }

    private static ForbiddenException notActiveAdmin() {
        return new ForbiddenException("지금 사용할 수 있는 시스템 관리자만 처리할 수 있습니다.");
    }

    UserEntity getManageableUser(Long actorId, Long userId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        UserEntity user = getUserById(userId);
        if (TenantContext.isAdmin()) {
            if (user.isAdmin() || isHomeInstitution(user)) {
                return user;
            }
            return getMemberOfCurrentInstitution(userId);
        }
        if (user.isAdmin()) {
            throw new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId);
        }
        if (userId.equals(actorId)) {
            throw new ForbiddenException("자기 계정은 직원 관리로 바꿀 수 없습니다.");
        }
        UserEntity target = isHomeInstitution(user) ? user : requireMemberWithoutHome(user);
        requireLocallyManageable(userId);
        return target;
    }

    private void requireLocallyManageable(Long userId) {
        String institution = TenantContext.requireTenantId();
        if (userInstitutionRepository.findInstitutionCodesByUserId(userId).stream().anyMatch(code -> !institution.equals(code))) {
            throw new ForbiddenException("여러 병원에 소속된 직원은 시스템 관리자만 관리할 수 있습니다.");
        }
        if (permissions.managesPeople(userId)) {
            throw new ForbiddenException("운영 권한을 가진 담당자의 계정은 시스템 관리자만 관리할 수 있습니다.");
        }
    }

    private void revokeTokens(Long userId) {
        tokenBlacklistService.revokeUserTokens(userId);
    }

    private UserEntity requireMemberWithoutHome(UserEntity user) {
        if (user.getInttCd() != null && !user.getInttCd().isBlank()) {
            throw new NotFoundException("사용자를 찾을 수 없습니다. ID: " + user.getId());
        }
        return getMemberOfCurrentInstitution(user.getId());
    }

    private static boolean isHomeInstitution(UserEntity user) {
        return TenantContext.requireTenantId().equals(user.getInttCd());
    }

    private void requireApprovedDepartment(UserEntity user, List<String> requested) {
        if (user.getDepartment() == null) {
            return;
        }
        List<String> institutions = requested.isEmpty() && user.getInttCd() != null && !user.getInttCd().isBlank()
                ? List.of(user.getInttCd()) : requested;
        requireActiveIn(new TreeSet<>(institutions), user.getDepartment().getId());
    }

    private void requireActiveIn(Set<String> institutions, Long departmentId) {
        institutions.forEach(code -> institutionDepartmentService.requireActive(code, departmentId,
                code + " 병원에서 쓰지 않는 부서입니다. 우리 병원 부서에서 먼저 켜거나 다른 부서로 바꿔 주세요."));
    }

    private void limitSuspensions(Long actorId, Long userId) {
        suspensionRepository.findByUserIdAndActiveOwnerIsNotNull(userId).stream()
                .filter(suspension -> suspension.getScope() == SuspensionScope.ACCOUNT)
                .forEach(suspension -> {
                    suspension.limitToInstitution(suspension.isWasPrimary());
                    auditService.logAuditRequired(actorId, "SUSPENSION_SCOPE", "User", String.valueOf(userId),
                            Map.of("suspensionScope", SuspensionScope.ACCOUNT, "suspensionActive", true),
                            Map.of("suspensionScope", SuspensionScope.INSTITUTION, "suspensionActive", true,
                                    "suspensionInstitution", suspension.getInttCd(),
                                    "institution", TenantContext.requireTenantId()), null, null);
                });
    }

    private Set<String> suspendedInstitutions(Long userId) {
        return suspensionRepository.findByUserIdAndActiveOwnerIsNotNull(userId).stream()
                .map(AccountSuspensionEntity::getInttCd)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private void requireNotSuspendedThere(Set<String> suspended, WaitApprovedRequest request) {
        if (suspended.isEmpty()) {
            return;
        }
        Set<String> blocked = request.getRole() == RoleType.ADMIN ? suspended : request.getInstitutionCodes().stream()
                .map(code -> institutionRepository.findActiveByInstitutionCode(code)
                        .map(InstitutionEntity::getInstitutionCode).orElse(code))
                .filter(suspended::contains)
                .collect(Collectors.toCollection(TreeSet::new));
        requireNoSuspension(blocked);
    }

    private static void requireNoSuspension(Set<String> blocked) {
        if (!blocked.isEmpty()) {
            throw new BusinessException("정지 중인 병원이 있어 승인할 수 없습니다. 시스템 관리자가 그 병원의 정지를 먼저 풀어야 합니다. 병원: "
                    + String.join(", ", blocked));
        }
    }

    private static void requireLocalApproval(WaitApprovedRequest request) {
        if (request.getRole() != RoleType.STAFF) {
            throw new ForbiddenException("의료진과 시스템 관리자 역할은 시스템 관리자만 줄 수 있습니다.");
        }
        if (!List.of(TenantContext.requireTenantId()).equals(request.getInstitutionCodes())) {
            throw new ForbiddenException("현재 병원 소속으로만 승인할 수 있습니다.");
        }
    }

    private void recordChange(Long actorId, String action, UserEntity user, Map<String, Object> before) {
        Map<String, Object> after = new HashMap<>(accountSnapshot(user));
        after.put("institution", TenantContext.requireTenantId());
        auditService.logAuditRequired(actorId, action, "User", String.valueOf(user.getId()), before, after, null, null);
    }

    private static Map<String, Object> accountSnapshot(UserEntity user) {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("role", user.getRole());
        snapshot.put("accountStatus", user.getAccountStatus());
        return snapshot;
    }
}
