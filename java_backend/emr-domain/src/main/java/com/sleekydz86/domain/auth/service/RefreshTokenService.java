package com.sleekydz86.domain.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import com.sleekydz86.core.security.jwt.JwtUtil;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RedisTemplate<String, String> redisTemplate;
    private final JwtUtil jwtUtil;

    @Value("${jwt.refresh-token-expiration:604800000}")
    private long refreshTokenExpiration;

    private static final String REFRESH_TOKEN_PREFIX = "refresh_token:";
    private static final String USER_TOKEN_PREFIX = "user_token:";

    @Transactional
    public void saveRefreshToken(Long userId, String refreshToken) {
        String tokenKey = REFRESH_TOKEN_PREFIX + refreshToken;
        String userKey = USER_TOKEN_PREFIX + userId;


        redisTemplate.opsForValue().set(tokenKey, String.valueOf(userId),
                refreshTokenExpiration, TimeUnit.MILLISECONDS);


        redisTemplate.opsForValue().set(userKey, refreshToken,
                refreshTokenExpiration, TimeUnit.MILLISECONDS);
    }


    public boolean validateRefreshToken(String refreshToken) {
        String tokenKey = REFRESH_TOKEN_PREFIX + refreshToken;

        if (!Boolean.TRUE.equals(redisTemplate.hasKey(tokenKey))) {
            return false;
        }

        try {
            jwtUtil.validateToken(refreshToken);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public Long consumeRefreshToken(String refreshToken) {
        String userIdStr = redisTemplate.opsForValue().getAndDelete(REFRESH_TOKEN_PREFIX + refreshToken);
        if (userIdStr == null) {
            return null;
        }
        return Long.parseLong(userIdStr);
    }

    public void revokeRefreshToken(Long userId, String refreshToken) {
        String tokenKey = REFRESH_TOKEN_PREFIX + refreshToken;
        String ownerId = redisTemplate.opsForValue().get(tokenKey);
        if (ownerId == null || !ownerId.equals(String.valueOf(userId))) {
            return;
        }
        redisTemplate.delete(tokenKey);
        String userKey = USER_TOKEN_PREFIX + userId;
        if (refreshToken.equals(redisTemplate.opsForValue().get(userKey))) {
            redisTemplate.delete(userKey);
        }
    }

    public Long getUserIdFromToken(String refreshToken) {
        String tokenKey = REFRESH_TOKEN_PREFIX + refreshToken;
        String userIdStr = redisTemplate.opsForValue().get(tokenKey);

        if (userIdStr == null) {
            return jwtUtil.getUserIdFromToken(refreshToken);
        }

        return Long.parseLong(userIdStr);
    }

    @Transactional
    public void deleteRefreshToken(Long userId) {
        String userKey = USER_TOKEN_PREFIX + userId;
        String refreshToken = redisTemplate.opsForValue().get(userKey);

        if (refreshToken != null) {
            String tokenKey = REFRESH_TOKEN_PREFIX + refreshToken;
            redisTemplate.delete(tokenKey);
        }

        redisTemplate.delete(userKey);
    }

    @Transactional
    public void rotateRefreshToken(Long userId, String oldRefreshToken, String newRefreshToken) {

        deleteRefreshToken(userId);

        saveRefreshToken(userId, newRefreshToken);
    }

    public void deleteAfterCommit(Long userId) {
        cleanUpAfterCommit(() -> deleteRefreshToken(userId));
    }

    public void revokeAfterCommit(Long userId, String refreshToken) {
        cleanUpAfterCommit(() -> revokeRefreshToken(userId, refreshToken));
    }

    private void cleanUpAfterCommit(Runnable cleanup) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cleanUp(cleanup);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cleanUp(cleanup);
            }
        });
    }

    private void cleanUp(Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException exception) {
            log.warn("Redis 의 갱신 토큰을 지우지 못했습니다. DB 의 폐기 기록으로 거절합니다. 원인 종류: {}",
                    exception.getClass().getSimpleName());
        }
    }
}
