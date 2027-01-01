package com.sleekydz86.domain.auth.service;

import lombok.extern.slf4j.Slf4j;
import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
import org.springframework.dao.DataAccessException;
import com.sleekydz86.core.security.jwt.ErrorCode;
import com.sleekydz86.core.security.jwt.CustomAuthenticationException;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TokenPair;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.domain.auth.dto.LoginRequest;
import com.sleekydz86.domain.auth.dto.RegisterRequest;
import com.sleekydz86.domain.auth.dto.TokenResponse;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.entity.EmploymentHistoryEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private static final String INVALID_REFRESH_TOKEN = "유효하지 않은 리프레시 토큰입니다.";
    private static final String SIGNUP_ACCOUNT = "signup:";
    private static final String REAUTHENTICATION_REQUIRED = "현재 기관 소속을 확인할 수 없습니다. 다시 로그인해 주세요.";

    private final UserRepository userRepository;
    private final UserInstitutionRepository userInstitutionRepository;
    private final DepartmentRepository departmentRepository;
    private final InstitutionService institutionService;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final AccountLockService accountLockService;
    private final EmailVerificationService emailVerificationService;
    private static final String NOT_INVITED_DEPARTMENT = "초대받은 병원에서 쓰는 부서만 고를 수 있습니다.";
    private final StaffInviteService staffInviteService;
    private final com.sleekydz86.domain.department.service.InstitutionDepartmentService institutionDepartmentService;
    private final com.sleekydz86.domain.user.service.EmailOwnershipService emailOwnershipService;
    private final AuditService auditService;
    private final TokenBlacklistService tokenBlacklistService;
    private final EventPublisher eventPublisher;
    private final EmploymentHistoryRepository employmentHistoryRepository;

    @Transactional
    public void register(RegisterRequest request) {
        StaffInviteService.Invite invite = staffInviteService.find(request.getInviteCode());
        String institutionCode = invite.institutionCode();
        if (request.getInttCd() != null && !request.getInttCd().isBlank() && !institutionCode.equals(request.getInttCd().trim())) {
            throw new BusinessException("초대받은 병원에만 가입할 수 있습니다.");
        }
        if (institutionDepartmentService.activeDepartments(institutionCode).stream().noneMatch(open -> open.getId().equals(request.getDepartmentId()))) {
            throw new BusinessException(NOT_INVITED_DEPARTMENT);
        }

        if (userRepository.existsByLoginId(request.getLoginId())) {
            throw new DuplicateException("이미 사용 중인 계정입니다.");
        }

        String employeeNo = request.getEmployeeNo().trim();
        if (userRepository.existsByInttCdAndEmployeeNo(institutionCode, employeeNo)
                || employmentHistoryRepository.existsByInttCdAndEmployeeNo(institutionCode, employeeNo)) {
            throw new DuplicateException("해당 기관에 이미 등록된 사원번호입니다.");
        }

        DepartmentEntity department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new NotFoundException("부서가 존재하지 않습니다."));

        if (!institutionService.existsActiveByCode(institutionCode)) {
            throw new NotFoundException("존재하지 않거나 비활성화된 기관입니다.");
        }

        LoginId loginId = LoginId.of(request.getLoginId());
        Password password = Password.fromPlainText(request.getPassword(), passwordEncoder);
        Email email = request.getEmail() != null ? Email.of(request.getEmail()) : null;
        PhoneNumber telNum = request.getTelNum() != null ? PhoneNumber.of(request.getTelNum()) : null;

        UserEntity user = UserEntity.builder()
                .role(com.sleekydz86.domain.user.type.RoleType.WAIT)
                .accountStatus(AccountStatus.WAITING_APPROVAL)
                .employeeNo(employeeNo)
                .loginId(loginId)
                .password(password)
                .department(department)
                .name(request.getName())
                .gender(request.getGender())
                .address(request.getAddress())
                .email(email)
                .telNum(telNum)
                .birth(request.getBirth() != null ? request.getBirth().atStartOfDay() : null)
                .hireDate(request.getHireDate() != null ? request.getHireDate().atStartOfDay() : null)
                .inttCd(institutionCode)
                .build();

        if (!emailVerificationService.verifyCode(SIGNUP_ACCOUNT + invite.id(), email.getValue(), request.getEmailCode().trim())) {
            throw new BusinessException("인증 코드가 맞지 않거나 시간이 지났습니다. 코드를 다시 받아 주세요.");
        }
        staffInviteService.use(invite);
        institutionDepartmentService.requireActive(institutionCode, request.getDepartmentId(), NOT_INVITED_DEPARTMENT);

        UserEntity savedUser = userRepository.save(user);
        staffInviteService.recordUsed(invite, savedUser.getId());
        emailOwnershipService.recordVerified(savedUser, email);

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
                    .memo("신규 입사 (1회차)")
                    .build();
            employmentHistoryRepository.save(initialHistory);
        }

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserRegisteredEvent(
                savedUser.getId(),
                savedUser.getLoginIdValue(),
                savedUser.getRole().name()));
    }

    public void sendSignupEmailCode(String inviteCode, String email) {
        StaffInviteService.Invite invite = staffInviteService.find(inviteCode);
        if (!emailVerificationService.sendVerificationCode(SIGNUP_ACCOUNT + invite.id(), Email.of(email).getValue(), "직원 가입 인증 코드")) {
            throw new BusinessException("인증 코드를 지금 보낼 수 없습니다. 1분 뒤 다시 시도해 주세요.");
        }
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        LoginSession session = LoginSession.start();

        accountLockService.checkAccountLock(request.getLoginId());

        UserEntity user = userRepository.findByLoginId(request.getLoginId())
                .orElseThrow(() -> new UnauthorizedException("존재하지 않는 사용자입니다."));

        String loginId = user.getLoginIdValue();
        if (accountLockService.tooManyAttempts(loginId)) {
            throw new UnauthorizedException("계정이 잠겼습니다. 잠시 후 다시 시도해주세요.");
        }
        if (!user.verifyPassword(request.getPassword(), passwordEncoder)) {
            accountLockService.recordFailedAttempt(loginId);
            throw new UnauthorizedException("비밀번호가 일치하지 않습니다.");
        }

        if (!user.canLogin()) {
            accountLockService.releaseAttempt(loginId);
            String message = switch (user.getAccountStatus()) {
                case WAITING_APPROVAL -> "관리자 승인 대기 중인 계정입니다.";
                case SUSPENDED -> "정지된 계정입니다. 시스템 운영자에게 연락해 주세요.";
                case RETIRED -> "퇴직 처리된 계정입니다.";
                case ACTIVE -> "로그인할 수 없는 계정입니다.";
            };
            throw new UnauthorizedException(message);
        }

        accountLockService.clearFailedAttempts(loginId);

        String primaryInstitutionCode = null;
        if (!user.isAdmin()) {
            primaryInstitutionCode = loginInstitution(user.getId());
        }

        TokenPair tokenPair = jwtUtil.generateTokens(user, primaryInstitutionCode, session);
        TokenResponse tokenResponse = TokenResponse.of(
                tokenPair.getAccessToken().getValue(),
                tokenPair.getRefreshToken().getValue());

        refreshTokenService.saveRefreshToken(user.getId(), tokenResponse.refreshToken());

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserLoggedInEvent(
                user.getId(),
                user.getLoginIdValue()));

        return tokenResponse;
    }

    private String loginInstitution(Long userId) {
        List<String> codes = new java.util.ArrayList<>();
        userInstitutionRepository.findPrimaryByUserId(userId)
                .ifPresent(primary -> codes.add(primary.getInstitutionCode()));
        userInstitutionRepository.findByUserId(userId)
                .forEach(membership -> codes.add(membership.getInstitutionCode()));
        if (codes.isEmpty()) {
            return null;
        }
        return codes.stream()
                .filter(institutionService::existsActiveByCode)
                .findFirst()
                .orElseThrow(() -> new UnauthorizedException("사용이 중지된 병원입니다. 관리자에게 문의하세요."));
    }

    @Transactional
    public void logout(String token) {
        logout(token, null);
    }

    @Transactional
    public void logout(String token, String refreshToken) {

        AccessToken access = jwtUtil.parseAccessToken(token);
        Long userId = access.getUserId();
        tokenBlacklistService.revokeSession(userId, access.getSessionId());

        if (refreshToken != null && !refreshToken.isBlank()) {
            revokeOwnRefreshSession(userId, access.getSessionId(), refreshToken);
            refreshTokenService.revokeAfterCommit(userId, refreshToken);
        } else {
            refreshTokenService.deleteAfterCommit(userId);
        }

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserLoggedOutEvent(userId));
    }

    private void revokeOwnRefreshSession(Long userId, String accessSessionId, String refreshToken) {
        RefreshToken parsed;
        try {
            parsed = jwtUtil.parseRefreshToken(refreshToken);
        } catch (RuntimeException e) {
            return;
        }
        String sessionId = parsed.getSessionId();
        if (userId.equals(parsed.getUserId()) && sessionId != null && !sessionId.equals(accessSessionId)) {
            tokenBlacklistService.revokeSession(userId, sessionId);
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TokenResponse refreshToken(String refreshToken) {

        RefreshToken parsed;
        try {
            parsed = jwtUtil.parseRefreshToken(refreshToken);
        } catch (RuntimeException e) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        if (tokenBlacklistService.isRefreshRevoked(parsed)) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        Long userId;
        try {
            userId = refreshTokenService.consumeRefreshToken(refreshToken);
        } catch (DataAccessException e) {
            log.error("갱신 토큰을 Redis 에서 확인하지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
            throw new CustomAuthenticationException(ErrorCode.TOKEN_CHECK_UNAVAILABLE);
        }
        if (userId == null || !userId.equals(parsed.getUserId())) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException(INVALID_REFRESH_TOKEN));

        if (!user.canLogin()) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        String institutionCode = user.isAdmin()
                ? keepActiveInstitution(parsed.getInttCd()) : keepVerifiedInstitution(userId, parsed.getInttCd());

        TokenPair tokenPair = jwtUtil.generateTokens(user, institutionCode, parsed.getSession());
        TokenResponse tokenResponse = TokenResponse.of(
                tokenPair.getAccessToken().getValue(),
                tokenPair.getRefreshToken().getValue());

        refreshTokenService.saveRefreshToken(userId, tokenResponse.refreshToken());

        return tokenResponse;
    }

    private String keepActiveInstitution(String tokenInstitution) {
        return tokenInstitution != null && institutionService.existsActiveByCode(tokenInstitution)
                ? tokenInstitution : null;
    }

    private String keepVerifiedInstitution(Long userId, String tokenInstitution) {
        List<String> memberships = userInstitutionRepository.findInstitutionCodesByUserId(userId);
        if (memberships == null || memberships.isEmpty()) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        if (tokenInstitution == null || !memberships.contains(tokenInstitution)
                || !institutionService.existsActiveByCode(tokenInstitution)) {
            throw new UnauthorizedException(REAUTHENTICATION_REQUIRED);
        }
        return tokenInstitution;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void requestPasswordReset(String loginId, String email) {
        userRepository.findByLoginId(loginId)
                .filter(user -> canReset(user, email))
                .ifPresent(user -> {
                    emailVerificationService.sendVerificationCode(user.getLoginIdValue(), user.getEmailValue(), "비밀번호 재설정 인증 코드");
                    eventPublisher.publish(new com.sleekydz86.core.event.domain.PasswordResetRequestedEvent(
                            user.getId(),
                            user.getEmailValue()));
                });
    }

    @Transactional
    public void resetPassword(String loginId, String email, String code, String newPassword) {
        Password password = Password.fromPlainText(newPassword, passwordEncoder);
        UserEntity user = userRepository.findByLoginId(loginId)
                .filter(found -> canReset(found, email))
                .filter(found -> emailVerificationService.verifyCode(found.getLoginIdValue(), found.getEmailValue(), code))
                .orElseThrow(() -> new UnauthorizedException("유효하지 않은 인증 코드입니다."));

        user.changePassword(password);
        userRepository.save(user);
        tokenBlacklistService.revokeUserTokens(user.getId());
        auditService.logAuditRequired(user.getId(), "PASSWORD_RESET_BY_EMAIL", "User", String.valueOf(user.getId()),
                null, null, null, null);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.PasswordResetCompletedEvent(
                user.getId(),
                user.getEmailValue()));
    }

    private boolean canReset(UserEntity user, String email) {
        return user.canLogin() && user.getEmailValue() != null && user.getEmailValue().equalsIgnoreCase(email.trim())
                && !emailOwnershipService.needsConfirmation(user);
    }
}
