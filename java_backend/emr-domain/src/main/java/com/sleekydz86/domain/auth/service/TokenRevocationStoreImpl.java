package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.security.jwt.TokenRevocationStore;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.domain.auth.repository.TokenRevocationRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenRevocationStoreImpl implements TokenRevocationStore {

    private static final long KEEP_MS = RefreshToken.EXPIRE_TIME_MS + Duration.ofDays(1).toMillis();

    private final TokenRevocationRepository repository;

    @Override
    @Transactional(readOnly = true)
    public Status find(Long userId, String sessionId) {
        String userKey = userKey(userId);
        List<String> keys = sessionId == null ? List.of(userKey) : List.of(userKey, sessionKey(sessionId));
        boolean sessionRevoked = false;
        Instant userRevokedAt = null;
        for (TokenRevocationRepository.Row row : repository.findRows(keys)) {
            if (row.getRevocationKey().equals(userKey)) {
                userRevokedAt = Instant.ofEpochMilli(row.getRevokedAtMs());
            } else {
                sessionRevoked = true;
            }
        }
        boolean accountActive = repository.findAccountStatus(userId).filter(AccountStatus.ACTIVE::equals).isPresent();
        return new Status(accountActive, sessionRevoked, userRevokedAt);
    }

    @Override
    @Transactional
    public void revokeSession(Long userId, String sessionId) {
        record(sessionKey(sessionId), userId, System.currentTimeMillis());
    }

    @Override
    @Transactional
    public void revokeUsers(Collection<Long> userIds, Instant revokedAt) {
        userIds.forEach(userId -> record(userKey(userId), userId, revokedAt.toEpochMilli()));
    }

    @Scheduled(cron = "${token-revocation.cleanup-cron:0 40 4 * * *}")
    @Transactional
    public void deleteExpired() {
        int deleted = repository.deleteExpired(System.currentTimeMillis());
        log.info("기한이 지난 토큰 폐기 기록을 지웠습니다. 건수: {}", deleted);
    }

    private void record(String key, Long userId, long revokedAt) {
        repository.record(key, userId, revokedAt, revokedAt + KEEP_MS);
    }

    private static String userKey(Long userId) {
        return "U:" + userId;
    }

    private static String sessionKey(String sessionId) {
        return "S:" + sessionId;
    }
}
