package com.sleekydz86.core.security.jwt;

import java.time.Instant;
import com.sleekydz86.core.security.jwt.TokenRevocationStore.Status;
import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class TokenBlacklistService {

    private static final int RECORD_ATTEMPTS = 5;
    private static final long RECORD_RETRY_MILLIS = 500;

    private final TokenRevocationStore store;
    private final long timeoutMillis;

    public TokenBlacklistService(TokenRevocationStore store,
                                 @Value("${token-revocation.check-timeout:3s}") Duration timeout) {
        this.store = store;
        this.timeoutMillis = timeout.toMillis();
    }

    public void requireActive(AccessToken token) {
        if (token.getSessionId() == null) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_RELOGIN_REQUIRED);
        }
        if (find(token.getUserId(), token.getSessionId()).revokes(token.getSession())) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_REVOKED);
        }
    }

    public boolean isRefreshRevoked(RefreshToken token) {
        return token.getSessionId() == null
                || find(token.getUserId(), token.getSessionId()).revokes(token.getSession());
    }

    public void revokeSession(Long userId, String sessionId) {
        if (sessionId == null) {
            throw new CustomAuthenticationException(ErrorCode.TOKEN_RELOGIN_REQUIRED);
        }
        store.revokeSession(userId, sessionId);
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
