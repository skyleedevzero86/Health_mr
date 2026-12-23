package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TokenPair;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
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
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private static final String INVALID_REFRESH_TOKEN = "유효하지 않은 리프레시 토큰입니다.";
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
    private final TokenBlacklistService tokenBlacklistService;
    private final EventPublisher eventPublisher;
    private final EmploymentHistoryRepository employmentHistoryRepository;

    @Transactional
    public void register(RegisterRequest request) {
        if (userRepository.existsByLoginId(request.getLoginId())) {
            throw new DuplicateException("이미 사용 중인 계정입니다.");
        }

        String institutionCode = request.getInttCd().trim();
        String employeeNo = request.getEmployeeNo().trim();
        if (userRepository.existsByInttCdAndEmployeeNo(institutionCode, employeeNo)) {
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
                    .memo("신규 입사 (1회차)")
                    .build();
            employmentHistoryRepository.save(initialHistory);
        }

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserRegisteredEvent(
                savedUser.getId(),
                savedUser.getLoginIdValue(),
                savedUser.getRole().name()));
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {

        accountLockService.checkAccountLock(request.getLoginId());

        UserEntity user = userRepository.findByLoginId(request.getLoginId())
                .orElseThrow(() -> new UnauthorizedException("존재하지 않는 사용자입니다."));

        if (!user.verifyPassword(request.getPassword(), passwordEncoder)) {
            accountLockService.recordFailedAttempt(request.getLoginId());
            throw new UnauthorizedException("비밀번호가 일치하지 않습니다.");
        }

        if (!user.canLogin()) {
            String message = switch (user.getAccountStatus()) {
                case WAITING_APPROVAL -> "관리자 승인 대기 중인 계정입니다.";
                case SUSPENDED -> "사용이 중지된 계정입니다. 관리자에게 문의하세요.";
                case RETIRED -> "퇴직 처리된 계정입니다.";
                case ACTIVE -> "로그인할 수 없는 계정입니다.";
            };
            throw new UnauthorizedException(message);
        }

        accountLockService.clearFailedAttempts(request.getLoginId());

        String primaryInstitutionCode = null;
        if (!user.isAdmin()) {
            primaryInstitutionCode = loginInstitution(user.getId());
        }

        TokenPair tokenPair = jwtUtil.generateTokens(user, primaryInstitutionCode);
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

        Long userId = jwtUtil.getUserIdFromToken(token);

        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenService.revokeRefreshToken(userId, refreshToken);
        } else {
            refreshTokenService.deleteRefreshToken(userId);
        }

        tokenBlacklistService.blacklistToken(token);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.UserLoggedOutEvent(userId));
    }

    @Transactional
    public TokenResponse refreshToken(String refreshToken) {

        RefreshToken parsed;
        try {
            parsed = jwtUtil.parseRefreshToken(refreshToken);
        } catch (RuntimeException e) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        Long userId = refreshTokenService.consumeRefreshToken(refreshToken);
        if (userId == null || !userId.equals(parsed.getUserId())) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException(INVALID_REFRESH_TOKEN));

        if (!user.canLogin()) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        if (tokenBlacklistService.isUserTokenRevoked(userId, parsed.getIssuedAt())) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }

        String institutionCode = user.isAdmin()
                ? keepActiveInstitution(parsed.getInttCd()) : keepVerifiedInstitution(userId, parsed.getInttCd());

        TokenPair tokenPair = jwtUtil.generateTokens(user, institutionCode);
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

    @Transactional
    public void requestPasswordReset(String email) {
        UserEntity user = userRepository.findByEmail(email)
                .orElseThrow(() -> new NotFoundException("해당 이메일로 등록된 사용자를 찾을 수 없습니다."));

        emailVerificationService.sendVerificationCode(email);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.PasswordResetRequestedEvent(
                user.getId(),
                user.getEmailValue()));
    }

    @Transactional
    public void resetPassword(String email, String code, String newPassword) {

        if (!emailVerificationService.verifyCode(email, code)) {
            throw new UnauthorizedException("유효하지 않은 인증 코드입니다.");
        }

        UserEntity user = userRepository.findByEmail(email)
                .orElseThrow(() -> new NotFoundException("해당 이메일로 등록된 사용자를 찾을 수 없습니다."));

        user.changePassword(newPassword, passwordEncoder);
        userRepository.save(user);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.PasswordResetCompletedEvent(
                user.getId(),
                user.getEmailValue()));
    }
}
