package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.jwt.CustomAuthenticationException;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.core.security.jwt.TokenPair;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.domain.auth.dto.TokenResponse;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceRefreshTokenTest {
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

    private static final String OLD = "old-refresh";
    private static final Long USER_ID = 7L;
    private static final Date ISSUED = Date.from(Instant.parse("2026-12-18T07:00:00Z"));

    private void givenParsed(Long subject) {
        when(jwtUtil.parseRefreshToken(OLD)).thenReturn(RefreshToken.of(OLD, subject, ISSUED, "T001"));
    }

    private UserEntity givenUser(boolean canLogin) {
        UserEntity user = mock(UserEntity.class);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(user.canLogin()).thenReturn(canLogin);
        org.mockito.Mockito.lenient().when(institutionService.existsActiveByCode(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        return user;
    }

    @Test
    @DisplayName("유효한 갱신 토큰은 한 번 소비되고 새 토큰 쌍이 발급되어 저장된다")
    void validRefreshIssuesNewPairAndStoresIt() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);
        UserEntity user = givenUser(true);
        when(tokenBlacklistService.isUserTokenRevoked(USER_ID, ISSUED.toInstant())).thenReturn(false);
        TokenPair pair = mock(TokenPair.class);
        when(pair.getAccessToken()).thenReturn(AccessToken.of("new-access", USER_ID, "STAFF", null, new Date()));
        when(pair.getRefreshToken()).thenReturn(RefreshToken.of("new-refresh", USER_ID, new Date()));
        when(userInstitutionRepository.findInstitutionCodesByUserId(USER_ID)).thenReturn(java.util.List.of("T001"));
        when(jwtUtil.generateTokens(user, "T001")).thenReturn(pair);

        // when
        TokenResponse response = authService.refreshToken(OLD);

        // then
        assertThat(response.accessToken()).isEqualTo("new-access");
        assertThat(response.refreshToken()).isEqualTo("new-refresh");
        verify(refreshTokenService).consumeRefreshToken(OLD);
        verify(refreshTokenService).saveRefreshToken(USER_ID, "new-refresh");
    }

    @Test
    @DisplayName("만료되거나 변조된 갱신 토큰은 저장소를 건드리지 않고 401 로 거절된다")
    void expiredOrForgedRefreshIsRejectedBeforeConsume() {
        // given
        when(jwtUtil.parseRefreshToken(OLD)).thenThrow(new CustomAuthenticationException("JWT가 만료되었습니다."));

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(refreshTokenService, never()).consumeRefreshToken(anyString());
        verify(jwtUtil, never()).generateTokens(any());
        verify(jwtUtil, never()).generateTokens(any(), any());
    }

    @Test
    @DisplayName("이미 쓰였거나 로그아웃으로 폐기된 갱신 토큰은 401 로 거절된다")
    void reusedOrRevokedRefreshIsRejected() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(null);

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(userRepository, never()).findById(anyLong());
        verify(jwtUtil, never()).generateTokens(any());
        verify(refreshTokenService, never()).saveRefreshToken(anyLong(), anyString());
    }

    @Test
    @DisplayName("토큰의 사용자와 저장소의 사용자가 다르면 401 로 거절된다")
    void subjectMismatchIsRejected() {
        // given
        givenParsed(99L);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(jwtUtil, never()).generateTokens(any());
        verify(jwtUtil, never()).generateTokens(any(), any());
    }

    @Test
    @DisplayName("사용자가 없으면 404 가 아니라 401 로 거절된다")
    void missingUserIsUnauthorized() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    @DisplayName("정지 퇴사 승인 대기 계정은 갱신할 수 없고 토큰도 다시 저장되지 않는다")
    void inactiveAccountCannotRefresh() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);
        givenUser(false);

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(jwtUtil, never()).generateTokens(any());
        verify(refreshTokenService, never()).saveRefreshToken(anyLong(), anyString());
    }

    @Test
    @DisplayName("비밀번호 변경이나 역할 변경으로 사용자 토큰이 폐기된 뒤에는 그 전에 발급된 갱신 토큰을 쓸 수 없다")
    void refreshIssuedBeforeUserRevocationIsRejected() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD)).thenReturn(USER_ID);
        givenUser(true);
        when(tokenBlacklistService.isUserTokenRevoked(USER_ID, ISSUED.toInstant())).thenReturn(true);

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(jwtUtil, never()).generateTokens(any());
        verify(jwtUtil, never()).generateTokens(any(), any());
    }

    @Test
    @DisplayName("로그아웃 때 갱신 토큰을 함께 보내면 그 세션의 갱신 토큰만 폐기한다")
    void logoutWithRefreshTokenRevokesThatSession() {
        // given
        when(jwtUtil.getUserIdFromToken("access")).thenReturn(USER_ID);

        // when
        authService.logout("access", OLD);

        // then
        verify(refreshTokenService).revokeRefreshToken(USER_ID, OLD);
        verify(refreshTokenService, never()).deleteRefreshToken(anyLong());
        verify(tokenBlacklistService).blacklistToken("access");
    }

    @Test
    @DisplayName("로그아웃 때 갱신 토큰이 없으면 기존처럼 사용자 기준으로 폐기한다")
    void logoutWithoutRefreshTokenKeepsExistingBehavior() {
        // given
        when(jwtUtil.getUserIdFromToken("access")).thenReturn(USER_ID);

        // when
        authService.logout("access", null);

        // then
        verify(refreshTokenService).deleteRefreshToken(USER_ID);
        verify(refreshTokenService, never()).revokeRefreshToken(anyLong(), anyString());
        verify(tokenBlacklistService).blacklistToken("access");
    }
}
