package com.sleekydz86.domain.auth.service;

import static org.mockito.Mockito.when;
import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.core.security.jwt.TokenPair;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthServiceRefreshInstitutionTest {
    @Mock UserRepository userRepository;
    @Mock UserInstitutionRepository userInstitutionRepository;
    @Mock DepartmentRepository departmentRepository;
    @Mock InstitutionService institutionService;
    @Mock PasswordEncoder passwordEncoder;
    @Mock JwtUtil jwtUtil;
    @Mock RefreshTokenService refreshTokenService;
    @Mock AccountLockService accountLockService;
    @Mock EmailVerificationService emailVerificationService;
    @Mock TokenBlacklistService tokenBlacklistService;
    @Mock EventPublisher eventPublisher;
    @Mock EmploymentHistoryRepository employmentHistoryRepository;
    @InjectMocks AuthService authService;

    private static final String OLD = "synthetic-old-refresh";
    private static final Long USER_ID = 7L;
    private static final Date ISSUED = Date.from(Instant.parse("2026-12-19T01:00:00Z"));

    private UserEntity user;

    @BeforeEach
    void setUp() {
        user = mock(UserEntity.class);
        lenient().when(user.getId()).thenReturn(USER_ID);
        lenient().when(user.canLogin()).thenReturn(true);
        lenient().when(institutionService.existsActiveByCode(anyString())).thenReturn(true);
        lenient().when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);
        lenient().when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        lenient().when(tokenBlacklistService.isRefreshRevoked(any())).thenReturn(false);
        TokenPair pair = mock(TokenPair.class);
        lenient().when(pair.getAccessToken()).thenReturn(AccessToken.of("synthetic-access", USER_ID, "STAFF", "T001", new Date()));
        lenient().when(pair.getRefreshToken()).thenReturn(RefreshToken.of("synthetic-new-refresh", USER_ID, new Date()));
        lenient().when(jwtUtil.generateTokens(any())).thenReturn(pair);
        lenient().when(jwtUtil.generateTokens(any(), any(), any())).thenReturn(pair);
    }

    private void givenRefreshTokenInstitution(String inttCd) {
        lenient().when(jwtUtil.parseRefreshToken(OLD)).thenReturn(RefreshToken.of(OLD, USER_ID, ISSUED, inttCd));
    }

    private void givenMemberships(String primary, List<String> codes) {
        lenient().when(userInstitutionRepository.findInstitutionCodesByUserId(USER_ID)).thenReturn(codes);
        if (primary == null) {
            lenient().when(userInstitutionRepository.findPrimaryByUserId(USER_ID)).thenReturn(Optional.empty());
            lenient().when(userInstitutionRepository.findByUserId(USER_ID)).thenReturn(List.of());
            return;
        }
        InstitutionEntity institution = mock(InstitutionEntity.class);
        lenient().when(institution.getInstitutionCode()).thenReturn(primary);
        UserInstitution membership = mock(UserInstitution.class);
        lenient().when(membership.getInstitution()).thenReturn(institution);
        lenient().when(membership.getIsPrimary()).thenReturn(true);
        lenient().when(userInstitutionRepository.findPrimaryByUserId(USER_ID)).thenReturn(Optional.of(membership));
        lenient().when(userInstitutionRepository.findByUserId(USER_ID)).thenReturn(List.of(membership));
    }

    private void assertReauthenticationRequired(Throwable thrown) {
        assertThat(thrown).as("보안 재인증 요구").isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("다시 로그인");
        assertRejectedWithoutNewToken(thrown);
    }

    private void assertMembershipMissing(Throwable thrown) {
        assertThat(thrown).as("보안 소속 없음 거부").isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("유효하지 않은 리프레시 토큰");
        assertRejectedWithoutNewToken(thrown);
    }

    private void assertRejectedWithoutNewToken(Throwable thrown) {
        assertThat(thrown).isNotNull();
        verify(jwtUtil, never()).generateTokens(any(), any(), any());
        verify(jwtUtil, never()).generateTokens(any());
        verify(refreshTokenService, never()).saveRefreshToken(anyLong(), anyString());
    }

    @Test
    @DisplayName("사용이 중지된 병원의 직원은 갱신 토큰으로 새 토큰을 받지 못한다")
    void suspendedInstitutionStaffCannotRefresh() {
        // given
        givenRefreshTokenInstitution("T001");
        givenMemberships("T001", List.of("T001"));
        when(institutionService.existsActiveByCode("T001")).thenReturn(false);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> authService.refreshToken(OLD));

        // then
        assertReauthenticationRequired(thrown);
    }

    @Test
    @DisplayName("N2 단일 기관 사용자의 갱신 토큰은 현재 기관을 유지한다")
    void singleInstitutionUserKeepsInstitution() {
        // given
        givenRefreshTokenInstitution("T001");
        givenMemberships("T001", List.of("T001"));

        // when
        authService.refreshToken(OLD);

        // then
        verify(jwtUtil).generateTokens(eq(user), eq("T001"), any());
        verify(jwtUtil, never()).generateTokens(user);
    }

    @Test
    @DisplayName("복수 기관 사용자가 주 소속이 아닌 기관을 쓰고 있으면 갱신 뒤에도 그 기관을 유지한다")
    void multiInstitutionUserKeepsNonPrimarySelection() {
        // given
        givenRefreshTokenInstitution("T003");
        givenMemberships("T001", List.of("T001", "T003"));

        // when
        authService.refreshToken(OLD);

        // then
        verify(jwtUtil).generateTokens(eq(user), eq("T003"), any());
    }

    @Test
    @DisplayName("로그인 뒤 주 소속이 바뀌어도 갱신은 새 주 소속으로 전환하지 않고 현재 기관을 유지한다")
    void primaryChangeDoesNotSwitchCurrentInstitution() {
        // given
        givenRefreshTokenInstitution("T001");
        givenMemberships("T003", List.of("T001", "T003"));

        // when
        authService.refreshToken(OLD);

        // then
        verify(jwtUtil).generateTokens(eq(user), eq("T001"), any());
        verify(jwtUtil, never()).generateTokens(eq(user), eq("T003"), any());
    }

    @Test
    @DisplayName("현재 기관 소속이 해제되면 남은 소속으로 자동 전환하지 않고 재인증을 요구한다")
    void removedCurrentMembershipRequiresReauthentication() {
        // given
        givenRefreshTokenInstitution("T002");
        givenMemberships("T001", List.of("T001", "T003"));

        // when
        Throwable thrown = catchThrowable(() -> authService.refreshToken(OLD));

        // then
        assertReauthenticationRequired(thrown);
    }

    @Test
    @DisplayName("기관 클레임이 없는 기존 갱신 토큰은 소속이 있어도 재인증을 요구한다")
    void legacyRefreshTokenWithoutInstitutionRequiresReauthentication() {
        // given
        givenRefreshTokenInstitution(null);
        givenMemberships("T001", List.of("T001"));

        // when
        Throwable thrown = catchThrowable(() -> authService.refreshToken(OLD));

        // then
        assertReauthenticationRequired(thrown);
    }

    @Test
    @DisplayName("D2 갱신 시점에 소속 기관이 하나도 없으면 새 토큰을 주지 않는다")
    void refreshWithoutAnyMembershipIsRejected() {
        // given
        givenRefreshTokenInstitution("T001");
        givenMemberships(null, List.of());

        // when
        Throwable thrown = catchThrowable(() -> authService.refreshToken(OLD));

        // then
        assertMembershipMissing(thrown);
    }

    @Test
    @DisplayName("소속 목록이 비어 있으면 주 소속 행이 남아 있어도 갱신을 거부한다")
    void emptyMembershipListRejectsEvenWithPrimaryRow() {
        // given
        givenRefreshTokenInstitution("T001");
        givenMemberships("T001", List.of());

        // when
        Throwable thrown = catchThrowable(() -> authService.refreshToken(OLD));

        // then
        assertMembershipMissing(thrown);
    }

    @Test
    @DisplayName("ADMIN 갱신은 기관 없이 발급하고 소속 표를 보지 않는다")
    void adminRefreshCarriesNoInstitution() {
        // given
        givenRefreshTokenInstitution(null);
        lenient().when(user.isAdmin()).thenReturn(true);

        // when
        authService.refreshToken(OLD);

        // then
        verify(jwtUtil).generateTokens(eq(user), isNull(), any());
        verify(userInstitutionRepository, never()).findInstitutionCodesByUserId(anyLong());
    }
}
