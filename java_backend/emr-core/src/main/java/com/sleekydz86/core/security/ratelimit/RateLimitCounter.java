package com.sleekydz86.core.security.ratelimit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Component
public class RateLimitCounter {

    private static final String PREFIX = "rate:";
    private static final int FAILURES_BEFORE_LOCAL = 3;
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> COUNT = new DefaultRedisScript<>("""
            for i = 1, #KEYS do
              local count = redis.call('INCR', KEYS[i])
              local left = redis.call('PTTL', KEYS[i])
              if left < 0 then
                redis.call('PEXPIRE', KEYS[i], ARGV[1])
                left = tonumber(ARGV[1])
              end
              if count > tonumber(ARGV[i + 1]) then
                return {i, left}
              end
            end
            return {0, 0}
            """, List.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final long windowMillis;
    private final long timeoutMillis;
    private final long retryNanos;
    private final Map<String, Window> local = new ConcurrentHashMap<>();
    private final AtomicLong nextCleanup = new AtomicLong(System.nanoTime());
    private final AtomicLong redisRetryAt = new AtomicLong();
    private final AtomicInteger failures = new AtomicInteger();
    private volatile boolean redisDown;

    public RateLimitCounter(RedisTemplate<String, String> redisTemplate, RateLimitProperties properties) {
        this.redisTemplate = redisTemplate;
        this.windowMillis = properties.window().toMillis();
        this.timeoutMillis = properties.redisTimeout().toMillis();
        this.retryNanos = properties.redisRetry().toNanos();
    }

    public record Limit(String key, int max) {
    }

    public record Result(int exceeded, long retryAfterMillis) {

        public boolean allowed() {
            return exceeded < 0;
        }
    }

    private record Window(long endsAt, int count) {
    }

    public Result count(List<Limit> limits) {
        boolean probing = redisDown;
        if (probing) {
            long retryAt = redisRetryAt.get();
            if (System.nanoTime() - retryAt < 0 || !redisRetryAt.compareAndSet(retryAt, System.nanoTime() + retryNanos)) {
                return countLocally(limits);
            }
        }
        try {
            Result result = countInRedis(limits);
            failures.set(0);
            if (probing && redisDown) {
                redisDown = false;
                log.info("요청 제한 집계를 Redis 로 되돌렸습니다.");
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return countLocally(limits);
        } catch (Exception exception) {
            boolean repeated = failures.incrementAndGet() >= FAILURES_BEFORE_LOCAL;
            if (repeated && !redisDown) {
                redisRetryAt.set(System.nanoTime() + retryNanos);
                redisDown = true;
                log.warn("Redis 로 요청 수를 세지 못해 이 서버 안에서만 셉니다. 원인 종류: {}", exception.getClass().getSimpleName());
            }
            return countLocally(limits);
        }
    }

    private Result countInRedis(List<Limit> limits) throws InterruptedException, ExecutionException, TimeoutException {
        List<String> keys = limits.stream().map(limit -> PREFIX + limit.key()).toList();
        List<String> arguments = new ArrayList<>(List.of(String.valueOf(windowMillis)));
        limits.forEach(limit -> arguments.add(String.valueOf(limit.max())));
        FutureTask<List<?>> task = new FutureTask<>(() -> redisTemplate.execute(COUNT, keys, arguments.toArray()));
        Thread.ofVirtual().name("rate-limit").start(task);
        List<?> answer;
        try {
            answer = task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            task.cancel(true);
            throw exception;
        }
        if (answer == null || answer.size() != 2) {
            throw new IllegalStateException("Redis 응답 형식이 다릅니다.");
        }
        return new Result(((Number) answer.get(0)).intValue() - 1, ((Number) answer.get(1)).longValue());
    }

    private Result countLocally(List<Limit> limits) {
        long now = System.nanoTime();
        long cleanupAt = nextCleanup.get();
        if (now - cleanupAt >= 0 && nextCleanup.compareAndSet(cleanupAt, now + TimeUnit.MILLISECONDS.toNanos(windowMillis))) {
            local.values().removeIf(window -> now - window.endsAt() >= 0);
        }
        for (int i = 0; i < limits.size(); i++) {
            Window window = local.compute(limits.get(i).key(), (key, current) -> current == null || now - current.endsAt() >= 0
                    ? new Window(now + TimeUnit.MILLISECONDS.toNanos(windowMillis), 1)
                    : new Window(current.endsAt(), current.count() + 1));
            if (window.count() > limits.get(i).max()) {
                return new Result(i, TimeUnit.NANOSECONDS.toMillis(window.endsAt() - now));
            }
        }
        return new Result(-1, 0);
    }

    boolean isRedisDown() {
        return redisDown;
    }

    int localKeys() {
        return local.size();
    }
}
