package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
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
    private static final LoginSession SESSION = new LoginSession("session-of-this-login", Instant.parse("2026-12-18T06:00:00Z"));
    private static final Date ISSUED = Date.from(Instant.parse("2026-12-18T07:00:00Z"));

    private void givenParsed(Long subject) {
        when(jwtUtil.parseRefreshToken(OLD)).thenReturn(RefreshToken.of(OLD, subject, ISSUED, "T001", SESSION));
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
        TokenPair pair = mock(TokenPair.class);
        when(pair.getAccessToken()).thenReturn(AccessToken.of("new-access", USER_ID, "STAFF", null, new Date()));
        when(pair.getRefreshToken()).thenReturn(RefreshToken.of("new-refresh", USER_ID, new Date()));
        when(userInstitutionRepository.findInstitutionCodesByUserId(USER_ID)).thenReturn(java.util.List.of("T001"));
        when(jwtUtil.generateTokens(user, "T001", SESSION)).thenReturn(pair);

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
        verify(jwtUtil, never()).generateTokens(any(), any(), any());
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
        verify(jwtUtil, never()).generateTokens(any(), any(), any());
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
        when(tokenBlacklistService.isRefreshRevoked(any())).thenReturn(true);

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOf(UnauthorizedException.class);
        verify(refreshTokenService, never()).consumeRefreshToken(anyString());
        verify(jwtUtil, never()).generateTokens(any());
        verify(jwtUtil, never()).generateTokens(any(), any(), any());
    }

    @Test
    @DisplayName("폐기 여부를 확인하지 못하면 갱신 토큰을 소비하지 않고 확인 장애를 그대로 알린다")
    void refreshIsNotConsumedWhenRevocationIsUnknown() {
        // given
        givenParsed(USER_ID);
        when(tokenBlacklistService.isRefreshRevoked(any()))
                .thenThrow(new CustomAuthenticationException(com.sleekydz86.core.security.jwt.ErrorCode.TOKEN_CHECK_UNAVAILABLE));

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOfSatisfying(CustomAuthenticationException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(com.sleekydz86.core.security.jwt.ErrorCode.TOKEN_CHECK_UNAVAILABLE));
        verify(refreshTokenService, never()).consumeRefreshToken(anyString());
    }

    @Test
    @DisplayName("다른 직원의 갱신 토큰을 함께 보내도 그 직원의 로그인은 폐기되지 않는다")
    void logoutDoesNotRevokeSomeoneElsesSession() {
        // given
        when(jwtUtil.parseAccessToken("access")).thenReturn(AccessToken.of("access", USER_ID, "STAFF", "T001", new Date(), SESSION));
        when(jwtUtil.parseRefreshToken(OLD)).thenReturn(RefreshToken.of(OLD, 99L, ISSUED, "T001", new LoginSession("someone-else", ISSUED.toInstant())));

        // when
        authService.logout("access", OLD);

        // then
        verify(tokenBlacklistService).revokeSession(USER_ID, SESSION.id());
        verify(tokenBlacklistService, never()).revokeSession(any(), org.mockito.ArgumentMatchers.eq("someone-else"));
    }

    @Test
    @DisplayName("DB 에 로그아웃을 적지 못하면 로그아웃이 성공했다고 답하지 않는다")
    void logoutFailsWhenRevocationIsNotRecorded() {
        // given
        when(jwtUtil.parseAccessToken("access")).thenReturn(AccessToken.of("access", USER_ID, "STAFF", "T001", new Date(), SESSION));
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("연결 실패"))
                .when(tokenBlacklistService).revokeSession(USER_ID, SESSION.id());

        // when
        // then
        assertThatThrownBy(() -> authService.logout("access", OLD))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        verify(refreshTokenService, never()).revokeAfterCommit(anyLong(), anyString());
    }

    @Test
    @DisplayName("Redis 가 끊겨 갱신 토큰을 확인하지 못하면 잘못된 토큰이 아니라 확인 장애로 알린다")
    void refreshReportsUnavailableWhenRedisIsDown() {
        // given
        givenParsed(USER_ID);
        when(refreshTokenService.consumeRefreshToken(OLD))
                .thenThrow(new org.springframework.dao.QueryTimeoutException("응답 없음"));

        // when
        // then
        assertThatThrownBy(() -> authService.refreshToken(OLD))
                .isInstanceOfSatisfying(CustomAuthenticationException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(com.sleekydz86.core.security.jwt.ErrorCode.TOKEN_CHECK_UNAVAILABLE));
        verify(jwtUtil, never()).generateTokens(any(), any(), any());
    }

    @Test
    @DisplayName("로그아웃 때 갱신 토큰을 함께 보내면 그 세션의 갱신 토큰만 폐기한다")
    void logoutWithRefreshTokenRevokesThatSession() {
        // given
        when(jwtUtil.parseAccessToken("access")).thenReturn(AccessToken.of("access", USER_ID, "STAFF", "T001", new Date(), SESSION));
        when(jwtUtil.parseRefreshToken(OLD)).thenReturn(RefreshToken.of(OLD, USER_ID, ISSUED, "T001", new LoginSession("older-session", ISSUED.toInstant())));

        // when
        authService.logout("access", OLD);

        // then
        verify(tokenBlacklistService).revokeSession(USER_ID, "older-session");
        verify(refreshTokenService).revokeAfterCommit(USER_ID, OLD);
        verify(refreshTokenService, never()).deleteAfterCommit(anyLong());
        verify(tokenBlacklistService).revokeSession(USER_ID, SESSION.id());
    }

    @Test
    @DisplayName("로그아웃 때 갱신 토큰이 없으면 기존처럼 사용자 기준으로 폐기한다")
    void logoutWithoutRefreshTokenKeepsExistingBehavior() {
        // given
        when(jwtUtil.parseAccessToken("access")).thenReturn(AccessToken.of("access", USER_ID, "STAFF", "T001", new Date(), SESSION));

        // when
        authService.logout("access", null);

        // then
        verify(refreshTokenService).deleteAfterCommit(USER_ID);
        verify(refreshTokenService, never()).revokeAfterCommit(anyLong(), anyString());
        verify(tokenBlacklistService).revokeSession(USER_ID, SESSION.id());
    }
}
