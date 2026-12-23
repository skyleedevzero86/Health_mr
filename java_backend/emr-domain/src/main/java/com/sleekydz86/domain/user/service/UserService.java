package com.sleekydz86.domain.user.service;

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
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.dto.EmploymentHistoryResponse;
import com.sleekydz86.domain.user.dto.UserCreateRequest;
import com.sleekydz86.domain.user.dto.UserUpdateRequest;
import com.sleekydz86.domain.user.dto.UserRehireRequest;
import com.sleekydz86.domain.user.dto.WaitApprovedRequest;
import com.sleekydz86.domain.user.entity.EmploymentHistoryEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService implements BaseService<UserEntity, Long> {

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
    private final AuditService auditService;

    public UserEntity getUserById(Long userId) {
        return validateExists(userRepository, userId, "사용자를 찾을 수 없습니다. ID: " + userId);
    }

    public UserEntity getUserInInstitution(Long userId) {
        if (TenantContext.isAdmin()) {
            return getUserById(userId);
        }
        return getMemberOfCurrentInstitution(userId);
    }

    public UserEntity getMemberOfCurrentInstitution(Long userId) {
        String institution = TenantContext.requireTenantId();
        UserEntity user = getUserById(userId);
        if (userInstitutionRepository.findByUserIdAndInstitutionCode(userId, institution).isEmpty()) {
            throw new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId);
        }
        return user;
    }

    public List<UserEntity> getUsersByRoleInInstitution(RoleType role) {
        if (TenantContext.isAdmin()) {
            return getUsersByRole(role);
        }
        return userRepository.findActiveByInstitution(TenantContext.requireTenantId()).stream()
                .filter(u -> u.getRole() == role)
                .toList();
    }

    public List<UserEntity> getUsersByDepartmentInInstitution(Long departmentId) {
        if (TenantContext.isAdmin()) {
            return getUsersByDepartment(departmentId);
        }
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

    public Page<UserEntity> getAllUsers(Pageable pageable) {
        return userRepository.findAll(pageable);
    }

    public List<UserEntity> getUsersByDepartment(Long departmentId) {
        return userRepository.findByDepartmentId(departmentId);
    }

    public List<UserEntity> getUsersByRole(RoleType role) {
        return userRepository.findAllByRole(role);
    }

    public List<UserEntity> getUsersToBeApproved() {
        return userRepository.findAllByAccountStatus(AccountStatus.WAITING_APPROVAL);
    }

    @Transactional
    public UserEntity createUser(UserCreateRequest request) {

        validateNotDuplicate(userRepository.existsByLoginId(request.getLoginId()),
                "이미 사용 중인 계정입니다.");
        String employeeNo = request.getEmployeeNo().trim();
        boolean duplicateEmployeeNo = request.getInttCd() == null || request.getInttCd().isBlank()
                ? userRepository.existsByEmployeeNo(employeeNo)
                : userRepository.existsByInttCdAndEmployeeNo(request.getInttCd().trim(), employeeNo);
        validateNotDuplicate(duplicateEmployeeNo, "이미 등록된 사원번호입니다.");
        if (request.getEmail() != null) {
            validateNotDuplicate(userRepository.existsByEmail(request.getEmail()),
                    "이미 사용 중인 이메일입니다.");
        }

        if (request.getInttCd() != null && !request.getInttCd().isBlank()) {
            if (!institutionService.existsActiveByCode(request.getInttCd())) {
                throw new NotFoundException("존재하지 않거나 비활성화된 기관입니다.");
            }
        }

        DepartmentEntity department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new NotFoundException("부서가 존재하지 않습니다."));

        UserEntity.UserEntityBuilder builder = request.toEntityBuilder(department);
        UserEntity user = builder
                .password(Password.fromPlainText(request.getPassword(), passwordEncoder))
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

        return savedUser;
    }

    @Transactional
    public UserEntity updateUser(Long userId, UserUpdateRequest request) {
        UserEntity user = getUserById(userId);


        user.updateProfile(
                request.getName(),
                request.getGender(),
                request.getAddress()
        );

        if (request.getEmail() != null) {
            com.sleekydz86.domain.common.valueobject.Email newEmail = request.getEmailValueObject();
            validateNotDuplicate(
                    userRepository.existsByEmail(newEmail.getValue()) &&
                            (user.getEmail() == null || !user.getEmail().equals(newEmail)),
                    "이미 사용 중인 이메일입니다.");
            user.changeEmail(newEmail);
        }

        if (request.getTelNum() != null) {
            PhoneNumber newPhoneNumber = request.getTelNumValueObject();
            user.changePhoneNumber(newPhoneNumber);
        }


        return userRepository.save(user);
    }

    @Transactional
    public UserEntity changeDepartment(Long actorId, Long userId, Long departmentId) {
        UserEntity user = getUserById(userId);
        DepartmentEntity department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new NotFoundException("부서를 찾을 수 없습니다."));
        Map<String, Object> before = departmentSnapshot(user.getDepartment());
        user.changeDepartment(department);
        UserEntity saved = userRepository.save(user);
        auditService.logAuditRequired(actorId, "UPDATE", "UserDepartment", String.valueOf(userId),
                before, departmentSnapshot(department), null, null);
        return saved;
    }

    private Map<String, Object> departmentSnapshot(DepartmentEntity department) {
        return department == null ? Map.of() : Map.of("departmentId", department.getId());
    }

    @Transactional
    public void deleteUser(Long userId) {
        UserEntity user = getUserById(userId);
        userRepository.delete(user);
    }

    @Transactional
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        UserEntity user = getUserById(userId);

        if (!user.verifyPassword(oldPassword, passwordEncoder)) {
            throw new IllegalArgumentException("기존 비밀번호가 일치하지 않습니다.");
        }

        user.changePassword(newPassword, passwordEncoder);
        userRepository.save(user);
        tokenBlacklistService.revokeUserTokens(userId);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserPasswordChangedEvent(
                user.getId(),
                user.getLoginIdValue()
        ));
    }

    @Transactional
    public void resetPassword(Long userId, String newPassword) {
        UserEntity user = getUserById(userId);
        user.changePassword(newPassword, passwordEncoder);
        userRepository.save(user);
        tokenBlacklistService.revokeUserTokens(userId);
    }

    @Transactional
    public void activateUser(Long userId) {
        UserEntity user = getUserById(userId);
        user.activate();
        userRepository.save(user);
        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    if (history.getEmploymentStatus() != AccountStatus.RETIRED) {
                        history.updateStatus(AccountStatus.ACTIVE);
                        employmentHistoryRepository.save(history);
                    }
                });
    }

    @Transactional
    public void deactivateUser(Long userId) {
        UserEntity user = getUserById(userId);
        user.suspend();
        userRepository.save(user);
        refreshTokenService.deleteRefreshToken(userId);
        tokenBlacklistService.revokeUserTokens(userId);
        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    if (history.getEmploymentStatus() != AccountStatus.RETIRED) {
                        history.updateStatus(AccountStatus.SUSPENDED);
                        employmentHistoryRepository.save(history);
                    }
                });
    }

    @Transactional
    public void retireUser(Long userId) {
        UserEntity user = getUserById(userId);
        user.retire();
        userRepository.save(user);

        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    if (history.getEmploymentStatus() != AccountStatus.RETIRED) {
                        history.recordRetirement(LocalDateTime.now(), "퇴직 처리");
                        employmentHistoryRepository.save(history);
                    }
                });

        refreshTokenService.deleteRefreshToken(userId);
        tokenBlacklistService.revokeUserTokens(userId);
    }

    @Transactional
    public UserEntity requestRehire(Long userId, UserRehireRequest request) {
        UserEntity user = getUserById(userId);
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

        boolean usedByAnotherUser = userRepository.findByInttCdAndEmployeeNo(institutionCode, employeeNo)
                .filter(existing -> !existing.getId().equals(userId))
                .isPresent();
        validateNotDuplicate(usedByAnotherUser, "해당 기관에 이미 등록된 사원번호입니다.");

        userInstitutionRepository.deleteByUserId(userId);
        refreshTokenService.deleteRefreshToken(userId);
        tokenBlacklistService.revokeUserTokens(userId);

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

        return savedUser;
    }

    @Transactional
    public void changeUserRole(Long userId, RoleType roleType) {
        UserEntity user = getUserById(userId);
        user.changeRole(roleType, eventPublisher);
        userRepository.save(user);
        employmentHistoryRepository.findTopByUser_IdOrderByTenureSequenceDesc(userId)
                .ifPresent(history -> {
                    history.updateRole(roleType);
                    employmentHistoryRepository.save(history);
                });
        tokenBlacklistService.revokeUserTokens(userId);
    }

    @Transactional
    public void approveUserWithInstitutions(WaitApprovedRequest request) {
        UserEntity user = getUserById(request.getUserId());

        if (!user.isWaitingApproval()) {
            throw new IllegalStateException("승인 대기 상태의 사용자만 승인할 수 있습니다.");
        }
        boolean hasInstitution = request.getInstitutionCodes() != null && !request.getInstitutionCodes().isEmpty();
        if (request.getRole() == RoleType.ADMIN && !hasInstitution) {
            throw new BusinessException("관리자를 승인할 때는 소속 기관을 지정해야 합니다.");
        }
        user.approve(request.getRole(), eventPublisher);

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
                .ifPresent(history -> {
                    history.updateRole(request.getRole());
                    history.updateStatus(AccountStatus.ACTIVE);
                    employmentHistoryRepository.save(history);
                });

        userRepository.save(user);
    }

    public List<EmploymentHistoryResponse> getEmploymentHistories(Long userId) {
        getUserInInstitution(userId);
        return employmentHistoryRepository.findByUser_IdOrderByTenureSequenceDesc(userId).stream()
                .map(EmploymentHistoryResponse::from)
                .toList();
    }
}
