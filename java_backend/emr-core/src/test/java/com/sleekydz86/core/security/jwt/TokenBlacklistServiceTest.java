package com.sleekydz86.core.security.jwt;

import com.sleekydz86.core.security.jwt.TokenRevocationStore.Status;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceTest {

    private static final Long USER = 100L;
    private static final String SESSION = "login-1";
    private static final Instant ISSUED = Instant.ofEpochMilli(1_700_000_000_000L);

    private final TokenRevocationStore store = mock(TokenRevocationStore.class);
    private final TokenBlacklistService service = new TokenBlacklistService(store, Duration.ofMillis(300));

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    @DisplayName("폐기 기록이 없고 사용 중인 직원의 토큰은 통과한다")
    void activeTokenPasses() {
        // given
        when(store.find(USER, SESSION)).thenReturn(new Status(true, false, null));

        // when
        // then
        assertThatCode(() -> service.requireActive(access(SESSION))).doesNotThrowAnyException();
        assertThat(service.isRefreshRevoked(refresh(SESSION))).isFalse();
    }

    @Test
    @DisplayName("로그아웃한 로그인의 액세스 토큰과 갱신 토큰은 모두 폐기로 거절된다")
    void revokedSessionIsRefused() {
        // given
        when(store.find(USER, SESSION)).thenReturn(new Status(true, true, null));

        // when
        // then
        assertRefused(SESSION, ErrorCode.TOKEN_REVOKED);
        assertThat(service.isRefreshRevoked(refresh(SESSION))).isTrue();
    }

    @Test
    @DisplayName("폐기 시각과 같거나 앞서 시작한 로그인은 나중에 갱신한 토큰도 거절되고 뒤에 시작한 로그인은 통과한다")
    void userRevocationComparesIssuedTime() {
        // given
        when(store.find(USER, SESSION)).thenReturn(
                new Status(true, false, ISSUED.plusMillis(1)),
                new Status(true, false, ISSUED),
                new Status(true, false, ISSUED.minusMillis(1)));

        // when
        // then
        assertRefused(SESSION, ErrorCode.TOKEN_REVOKED);
        assertRefused(SESSION, ErrorCode.TOKEN_REVOKED);
        assertThatCode(() -> service.requireActive(access(SESSION))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("폐기 기록이 없어도 정지되었거나 없는 직원의 토큰은 거절된다")
    void inactiveAccountIsRefused() {
        // given
        when(store.find(USER, SESSION)).thenReturn(new Status(false, false, null));

        // when
        // then
        assertRefused(SESSION, ErrorCode.TOKEN_REVOKED);
    }

    @Test
    @DisplayName("로그인 번호가 없는 이전 토큰은 기록이 없다는 이유로 통과시키지 않고 다시 로그인하게 한다")
    void tokenWithoutSessionIsRefused() {
        // given
        when(store.find(any(), any())).thenReturn(new Status(true, false, null));

        // when
        // then
        assertRefused(null, ErrorCode.TOKEN_RELOGIN_REQUIRED);
        assertThat(service.isRefreshRevoked(refresh(null))).isTrue();
        verifyNoInteractions(store);
    }

    @Test
    @DisplayName("저장소 오류는 통과나 폐기가 아니라 확인 장애로 거절된다")
    void storeFailureIsReportedAsUnavailable() {
        // given
        when(store.find(USER, SESSION)).thenThrow(new DataAccessResourceFailureException("연결 실패"));

        // when
        // then
        assertRefused(SESSION, ErrorCode.TOKEN_CHECK_UNAVAILABLE);
        assertThatThrownBy(() -> service.isRefreshRevoked(refresh(SESSION)))
                .isInstanceOfSatisfying(CustomAuthenticationException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TOKEN_CHECK_UNAVAILABLE));
    }

    @Test
    @DisplayName("저장소가 답하지 않으면 정한 시간 안에 확인 장애로 거절된다")
    void slowStoreIsCutOff() {
        // given
        when(store.find(USER, SESSION)).thenAnswer(call -> {
            Thread.sleep(10_000);
            return new Status(true, false, null);
        });
        long started = System.nanoTime();

        // when
        assertRefused(SESSION, ErrorCode.TOKEN_CHECK_UNAVAILABLE);

        // then
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("직원 폐기는 바로 적고 저장이 끝난 뒤 그 시각으로 한 번 더 적으며 저장을 끝내는 쪽을 기다리게 하지 않는다")
    void userRevocationIsRecordedAgainAfterCommit() {
        // given
        TransactionSynchronizationManager.initSynchronization();
        service.revokeUserTokens(USER);
        verify(store).revokeUsers(eq(List.of(USER)), any());
        clearInvocations(store);
        Instant beforeCommit = Instant.now();
        CountDownLatch blocked = new CountDownLatch(1);
        doAnswer(call -> blocked.await(5, TimeUnit.SECONDS)).when(store).revokeUsers(any(), any());
        long started = System.nanoTime();

        // when
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        Duration waited = Duration.ofNanos(System.nanoTime() - started);
        blocked.countDown();

        // then
        assertThat(waited).isLessThan(Duration.ofSeconds(3));
        verify(store, timeout(5_000)).revokeUsers(eq(List.of(USER)), argThat(at -> !at.isBefore(beforeCommit)));
    }

    @Test
    @DisplayName("저장 뒤 폐기 기록이 잠깐 실패하면 같은 시각으로 다시 적는다")
    void secondRecordIsRetried() {
        // given
        TransactionSynchronizationManager.initSynchronization();
        service.revokeUserTokens(USER);
        clearInvocations(store);
        doThrow(new DataAccessResourceFailureException("연결 실패")).doNothing().when(store).revokeUsers(any(), any());

        // when
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        // then
        org.mockito.ArgumentCaptor<Instant> times = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(store, timeout(5_000).times(2)).revokeUsers(eq(List.of(USER)), times.capture());
        assertThat(times.getAllValues().get(0)).isEqualTo(times.getAllValues().get(1));
    }

    @Test
    @DisplayName("폐기 기록에 실패하면 숨기지 않고 부른 쪽 작업도 실패하게 한다")
    void failedRevocationIsNotHidden() {
        // given
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeSession(USER, SESSION);
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeUsers(eq(List.of(USER)), any());

        // when
        // then
        assertThatThrownBy(() -> service.revokeSession(USER, SESSION)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThatThrownBy(() -> service.revokeUserTokens(USER)).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    @DisplayName("끝내지 못한 로그아웃은 저장이 되살아나면 마저 적고 그 전에도 그 로그인을 통과시키지 않는다")
    void unfinishedLogoutIsRecordedLater() {
        // given
        TokenBlacklistService retrying = new TokenBlacklistService(store, Duration.ofMillis(300), Duration.ofMillis(50));
        when(store.find(USER, SESSION)).thenReturn(new Status(true, false, null));
        doThrow(new DataAccessResourceFailureException("연결 실패")).doThrow(new DataAccessResourceFailureException("연결 실패"))
                .doNothing().when(store).revokeSession(USER, SESSION);

        // when
        retrying.finishLogoutLater(access(SESSION));

        // then
        assertThatThrownBy(() -> retrying.requireActive(access(SESSION))).isInstanceOf(CustomAuthenticationException.class);
        verify(store, timeout(5_000).times(3)).revokeSession(USER, SESSION);
    }

    @Test
    @DisplayName("끝내지 못한 로그아웃이 있어도 다른 로그인은 그대로 통과한다")
    void unfinishedLogoutDoesNotTouchOthers() {
        // given
        when(store.find(USER, "login-2")).thenReturn(new Status(true, false, null));
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeSession(USER, SESSION);

        // when
        service.finishLogoutLater(access(SESSION));

        // then
        assertThatCode(() -> service.requireActive(access("login-2"))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("다른 저장 작업 안에서 끝내지 못한 로그아웃을 만나면 함께 되돌려질 기록을 적지 않고 확인 장애로 알린다")
    void unfinishedLogoutIsNotWrittenInsideTransaction() {
        // given
        when(store.find(USER, SESSION)).thenReturn(new Status(true, false, null));
        service.finishLogoutLater(access(SESSION));
        TransactionSynchronizationManager.setActualTransactionActive(true);

        // when
        // then
        assertRefused(SESSION, ErrorCode.TOKEN_CHECK_UNAVAILABLE);
        verify(store, org.mockito.Mockito.never()).revokeSession(any(), any());
    }

    private void assertRefused(String sessionId, ErrorCode expected) {
        assertThatThrownBy(() -> service.requireActive(access(sessionId)))
                .isInstanceOfSatisfying(CustomAuthenticationException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(expected));
    }

    private AccessToken access(String sessionId) {
        return AccessToken.of("access", USER, "STAFF", "T001", Date.from(ISSUED.plusSeconds(600)), session(sessionId));
    }

    private LoginSession session(String id) {
        return id == null ? null : new LoginSession(id, ISSUED);
    }

    private RefreshToken refresh(String sessionId) {
        return RefreshToken.of("refresh", USER, Date.from(ISSUED), "T001", session(sessionId));
    }
}
