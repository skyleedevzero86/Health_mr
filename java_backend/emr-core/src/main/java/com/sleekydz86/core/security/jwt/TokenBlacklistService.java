package com.sleekydz86.core.security.jwt;

import java.time.Instant;
import com.sleekydz86.core.security.jwt.TokenRevocationStore.Status;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class TokenBlacklistService {

    private static final int RECORD_ATTEMPTS = 5;
    private static final long RECORD_RETRY_MILLIS = 500;
    private static final Duration LOGOUT_RETRY = Duration.ofSeconds(5);
    private static final int UNFINISHED_LOGOUT_LIMIT = 10_000;

    private final TokenRevocationStore store;
    private final long timeoutMillis;
    private final long logoutRetryMillis;
    private final Map<String, Long> unfinishedLogouts = new ConcurrentHashMap<>();
    private final AtomicBoolean finishingLogouts = new AtomicBoolean();

    @Autowired
    public TokenBlacklistService(TokenRevocationStore store,
                                 @Value("${token-revocation.check-timeout:3s}") Duration timeout) {
        this(store, timeout, LOGOUT_RETRY);
    }

    TokenBlacklistService(TokenRevocationStore store, Duration timeout, Duration logoutRetry) {
        this.store = store;
        this.timeoutMillis = timeout.toMillis();
        this.logoutRetryMillis = logoutRetry.toMillis();
    }

    public void requireActive(AccessToken token) {
        if (token.getSessionId() == null) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_RELOGIN_REQUIRED);
        }
        if (isRevoked(token.getUserId(), token.getSessionId(), token.getSession())) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_REVOKED);
        }
    }

    public boolean isRefreshRevoked(RefreshToken token) {
        return token.getSessionId() == null
                || isRevoked(token.getUserId(), token.getSessionId(), token.getSession());
    }

    public void revokeSession(Long userId, String sessionId) {
        if (sessionId == null) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_RELOGIN_REQUIRED);
        }
        store.revokeSession(userId, sessionId);
    }

    public void finishLogoutLater(AccessToken token) {
        if (token.getSessionId() == null) {
            return;
        }
        if (unfinishedLogouts.size() >= UNFINISHED_LOGOUT_LIMIT) {
            log.error("끝내지 못한 로그아웃이 너무 많아 더 기억하지 못합니다. 건수: {}", unfinishedLogouts.size());
            return;
        }
        unfinishedLogouts.put(token.getSessionId(), token.getUserId());
        startFinishingLogouts();
    }

    private void startFinishingLogouts() {
        if (finishingLogouts.compareAndSet(false, true)) {
            Thread.ofVirtual().name("logout-finish").start(this::finishLogouts);
        }
    }

    private void finishLogouts() {
        try {
            while (!unfinishedLogouts.isEmpty()) {
                Thread.sleep(logoutRetryMillis);
                recordUnfinishedLogouts();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        } finally {
            finishingLogouts.set(false);
        }
        if (!unfinishedLogouts.isEmpty()) {
            startFinishingLogouts();
        }
    }

    private void recordUnfinishedLogouts() {
        for (Map.Entry<String, Long> logout : unfinishedLogouts.entrySet()) {
            try {
                recordLogout(logout.getValue(), logout.getKey());
            } catch (DataIntegrityViolationException exception) {
                log.error("끝내지 못한 로그아웃 한 건을 저장소가 거절해 다음 건으로 넘어갑니다. 남은 건수: {}", unfinishedLogouts.size());
            } catch (RuntimeException exception) {
                log.warn("끝내지 못한 로그아웃을 아직 적지 못했습니다. 남은 건수: {} 원인 종류: {}",
                        unfinishedLogouts.size(), exception.getClass().getSimpleName());
                return;
            }
        }
    }

    private void recordLogout(Long userId, String sessionId) {
        store.revokeSession(userId, sessionId);
        unfinishedLogouts.remove(sessionId);
    }

    private boolean isRevoked(Long userId, String sessionId, LoginSession session) {
        boolean unfinished = unfinishedLogouts.containsKey(sessionId);
        Status status = find(userId, sessionId);
        if (!unfinished || status.revokes(session)) {
            return status.revokes(session);
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw unavailable(new IllegalStateException("끝내지 못한 로그아웃"));
        }
        try {
            recordLogout(userId, sessionId);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
        return true;
    }

    public void revokeUserTokens(Long userId) {
        revokeUserTokens(List.of(userId));
    }

    public void revokeUserTokens(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        List<Long> targets = userIds.stream().distinct().sorted().toList();
        store.revokeUsers(targets, Instant.now());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    Instant committedAt = Instant.now();
                    Thread.ofVirtual().name("token-revoke").start(() -> revokeStartedBeforeCommit(targets, committedAt));
                }
            });
        }
    }

    private void revokeStartedBeforeCommit(List<Long> userIds, Instant committedAt) {
        for (int attempt = 1; attempt <= RECORD_ATTEMPTS; attempt++) {
            try {
                store.revokeUsers(userIds, committedAt);
                return;
            } catch (RuntimeException exception) {
                log.error("저장 직전에 시작한 로그인의 폐기 시각을 다시 적지 못했습니다. 처음 적은 폐기는 유지됩니다. {}번째 시도 직원 수: {} 원인 종류: {}",
                        attempt, userIds.size(), exception.getClass().getSimpleName());
            }
            try {
                Thread.sleep(RECORD_RETRY_MILLIS * attempt);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private Status find(Long userId, String sessionId) {
        try {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                return store.find(userId, sessionId);
            }
            FutureTask<Status> task = new FutureTask<>(() -> store.find(userId, sessionId));
            Thread.ofVirtual().name("token-check").start(task);
            try {
                return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
            } finally {
                task.cancel(true);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable(exception);
        } catch (Exception exception) {
            throw unavailable(exception);
        }
    }

    private CustomAuthenticationException unavailable(Exception exception) {
        log.error("토큰 폐기 여부를 확인하지 못해 요청을 거절합니다. 원인 종류: {}", exception.getClass().getSimpleName());
        return new CustomAuthenticationException(ErrorCode.TOKEN_CHECK_UNAVAILABLE);
    }
}
