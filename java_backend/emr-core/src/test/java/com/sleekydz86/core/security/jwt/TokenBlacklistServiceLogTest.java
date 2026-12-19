package com.sleekydz86.core.security.jwt;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceLogTest {

    private JwtUtil jwtUtil;
    private TokenBlacklistService service;
    private ListAppender<ILoggingEvent> appender;
    private Logger logger;
    private Level previousLevel;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        byte[] secret = new byte[64];
        new SecureRandom().nextBytes(secret);
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", Base64.getEncoder().encodeToString(secret));
        jwtUtil.init();
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new TokenBlacklistService(redisTemplate, jwtUtil);
        logger = (Logger) LoggerFactory.getLogger(TokenBlacklistService.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    @DisplayName("블랙리스트 등록 디버그 로그에는 토큰의 어떤 부분도 남지 않는다")
    void debugLogHasNoTokenFragment() {
        // given
        String token = jwtUtil.generateAccessToken(7L, "STAFF", "T001").getValue();

        // when
        service.blacklistToken(token);

        // then
        assertThat(appender.list).isNotEmpty();
        assertNoFragment(token);
    }

    @Test
    @DisplayName("형식이 깨진 토큰과 다른 키로 서명한 토큰의 실패 로그에도 토큰 조각이 남지 않는다")
    void failureLogsHaveNoTokenFragment() {
        // given
        byte[] otherKey = new byte[64];
        new SecureRandom().nextBytes(otherKey);
        String foreign = Jwts.builder().setSubject("7").setExpiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(otherKey), SignatureAlgorithm.HS512).compact();
        String malformed = "eyJhbGciOiJIUzUxMiJ9.bm90LWpzb24tcGF5bG9hZC1zZWdtZW50.c2lnbmF0dXJlLXNlZ21lbnQ";

        // when
        service.blacklistToken(foreign);
        service.blacklistToken(malformed);

        // then
        assertThat(appender.list).isNotEmpty();
        assertNoFragment(foreign);
        assertNoFragment(malformed);
    }

    private void assertNoFragment(String token) {
        List<String> texts = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            texts.add(event.getFormattedMessage());
            for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
                texts.add(String.valueOf(t.getMessage()));
            }
        }
        String all = String.join("\n", texts);
        String[] parts = token.split("\\.");
        assertThat(all).doesNotContain(token);
        assertThat(all).doesNotContain(token.substring(0, 20));
        for (String part : parts) {
            if (part.length() >= 8) {
                assertThat(all).doesNotContain(part.substring(0, 8));
            }
        }
    }
}
