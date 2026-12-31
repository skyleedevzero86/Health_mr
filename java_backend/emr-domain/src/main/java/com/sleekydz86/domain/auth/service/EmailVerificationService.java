package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.notification.service.NotificationService;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private static final String VERIFICATION_CODE_PREFIX = "email_verification:";
    private static final String SENT_PREFIX = "email_verification_sent:";
    private static final String ATTEMPT_PREFIX = "email_verification_attempt:";
    private static final Duration RESEND_WAIT = Duration.ofMinutes(1);
    private static final Duration ATTEMPT_WINDOW = Duration.ofHours(1);
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom random = new SecureRandom();

    private final RedisTemplate<String, String> redisTemplate;
    private final NotificationService notificationService;
    private final Executor eventTaskExecutor;
    private final BlindIndexService blindIndexService;

    @Value("${email.verification.code.length:6}")
    private int codeLength;

    @Value("${email.verification.code.expiry:600000}")
    private long codeExpiry;

    public boolean sendVerificationCode(String account, String email, String subject) {
        try {
            return issueCode(account, email, subject);
        } catch (DataAccessException e) {
            log.error("인증 코드를 Redis 에 저장하지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean issueCode(String account, String email, String subject) {
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(SENT_PREFIX + account, "1", RESEND_WAIT))) {
            return false;
        }
        String code = generateVerificationCode();
        redisTemplate.opsForValue().set(VERIFICATION_CODE_PREFIX + account, bind(code, email), codeExpiry, TimeUnit.MILLISECONDS);
        try {
            eventTaskExecutor.execute(() -> deliver(email, subject, "인증 코드: " + code));
            return true;
        } catch (RejectedExecutionException e) {
            log.error("인증 코드 메일을 맡기지 못했습니다. 보낼 메일이 밀려 있습니다");
            return false;
        }
    }

    public void discardCode(String account) {
        try {
            redisTemplate.delete(VERIFICATION_CODE_PREFIX + account);
        } catch (DataAccessException e) {
            log.warn("이메일이 바뀌기 전의 인증 코드를 Redis 에서 지우지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
        }
    }

    public boolean verifyCode(String account, String email, String code) {
        try {
            return consumeCode(account, bind(code, email));
        } catch (DataAccessException e) {
            log.error("인증 코드를 Redis 에서 확인하지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean consumeCode(String account, String expected) {
        String attemptKey = ATTEMPT_PREFIX + account;
        redisTemplate.opsForValue().setIfAbsent(attemptKey, "0", ATTEMPT_WINDOW);
        Long attempts = redisTemplate.opsForValue().increment(attemptKey);
        if (Long.valueOf(-1).equals(redisTemplate.getExpire(attemptKey))) {
            redisTemplate.expire(attemptKey, ATTEMPT_WINDOW);
        }
        String key = VERIFICATION_CODE_PREFIX + account;
        if (attempts == null || attempts > MAX_ATTEMPTS) {
            redisTemplate.delete(key);
            return false;
        }
        String storedCode = redisTemplate.opsForValue().get(key);
        if (storedCode == null || !MessageDigest.isEqual(storedCode.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))
                || !Boolean.TRUE.equals(redisTemplate.delete(key))) {
            return false;
        }
        redisTemplate.delete(attemptKey);
        return true;
    }

    private String bind(String code, String email) {
        return code + ":" + blindIndexService.hmacEmail(email);
    }

    public void notify(String email, String subject, String text) {
        try {
            eventTaskExecutor.execute(() -> deliver(email, subject, text));
        } catch (RejectedExecutionException e) {
            log.error("안내 메일을 맡기지 못했습니다. 보낼 메일이 밀려 있습니다");
        }
    }

    private void deliver(String email, String subject, String text) {
        try {
            notificationService.send(email, subject, text);
        } catch (RuntimeException e) {
            log.error("인증 코드나 안내 메일을 보내지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
        }
    }

    private String generateVerificationCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < codeLength; i++) {
            code.append(random.nextInt(10));
        }
        return code.toString();
    }
}
