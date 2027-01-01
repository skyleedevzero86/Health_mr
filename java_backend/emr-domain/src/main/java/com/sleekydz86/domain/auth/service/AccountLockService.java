package com.sleekydz86.domain.auth.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AccountLockService {

    private final RedisTemplate<String, String> redisTemplate;

    @Value("${account.lock.max-fail-attempts:5}")
    private int maxFailAttempts;

    @Value("${account.lock.lock-duration:1800000}")
    private long lockDuration;

    private static final String FAILED_ATTEMPT_PREFIX = "failed_attempt:";
    private static final String LOCKED_ACCOUNT_PREFIX = "locked_account:";
    private static final String RUNNING_ATTEMPT_PREFIX = "running_attempt:";
    private static final long FAILED_TTL_MILLIS = TimeUnit.HOURS.toMillis(1);
    private static final long RUNNING_TTL_MILLIS = TimeUnit.SECONDS.toMillis(30);
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[2]) == 1 then
              return 0
            end
            local max = tonumber(ARGV[1])
            local failed = math.min(tonumber(redis.call('GET', KEYS[1]) or '0'), max - 1)
            local running = tonumber(redis.call('GET', KEYS[3]) or '0')
            if failed + running >= max then
              return 0
            end
            redis.call('SET', KEYS[3], running + 1, 'PX', ARGV[2])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> FAIL = new DefaultRedisScript<>("""
            local max = tonumber(ARGV[1])
            local failed = math.min(tonumber(redis.call('GET', KEYS[1]) or '0'), max - 1) + 1
            if failed >= max then
              redis.call('SET', KEYS[2], 'locked', 'PX', ARGV[3])
              failed = max - 1
            end
            redis.call('SET', KEYS[1], failed, 'PX', ARGV[2])
            if tonumber(redis.call('GET', KEYS[3]) or '0') > 0 then
              redis.call('DECR', KEYS[3])
            end
            return failed
            """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if ARGV[1] == 'clear' then
              redis.call('DEL', KEYS[1])
            end
            if tonumber(redis.call('GET', KEYS[3]) or '0') > 0 then
              redis.call('DECR', KEYS[3])
            end
            return 0
            """, Long.class);

    public void checkAccountLock(String loginId) {
        String lockKey = LOCKED_ACCOUNT_PREFIX + loginId;

        if (Boolean.TRUE.equals(redisTemplate.hasKey(lockKey))) {
            throw new com.sleekydz86.core.common.exception.custom.UnauthorizedException(
                    "계정이 잠겼습니다. 잠시 후 다시 시도해주세요.");
        }
    }

    public boolean tooManyAttempts(String loginId) {
        return !Long.valueOf(1).equals(redisTemplate.execute(RESERVE, keys(loginId),
                String.valueOf(maxFailAttempts), String.valueOf(RUNNING_TTL_MILLIS)));
    }

    public void recordFailedAttempt(String loginId) {
        redisTemplate.execute(FAIL, keys(loginId),
                String.valueOf(maxFailAttempts), String.valueOf(FAILED_TTL_MILLIS), String.valueOf(lockDuration));
    }

    public void releaseAttempt(String loginId) {
        redisTemplate.execute(RELEASE, keys(loginId), "release");
    }

    public void clearFailedAttempts(String loginId) {
        redisTemplate.execute(RELEASE, keys(loginId), "clear");
    }

    private static List<String> keys(String loginId) {
        return List.of(FAILED_ATTEMPT_PREFIX + loginId, LOCKED_ACCOUNT_PREFIX + loginId, RUNNING_ATTEMPT_PREFIX + loginId);
    }

    public void unlockAccount(String loginId) {
        String lockKey = LOCKED_ACCOUNT_PREFIX + loginId;
        redisTemplate.delete(lockKey);
        clearFailedAttempts(loginId);
    }

    public boolean isAccountLocked(String loginId) {
        String lockKey = LOCKED_ACCOUNT_PREFIX + loginId;
        return Boolean.TRUE.equals(redisTemplate.hasKey(lockKey));
    }
}

