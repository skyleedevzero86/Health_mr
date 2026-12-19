package com.sleekydz86.core.security.jwt;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTokenLogTest {

    private JwtUtil jwtUtil;
    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void setUp() {
        byte[] secret = new byte[64];
        new SecureRandom().nextBytes(secret);
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", Base64.getEncoder().encodeToString(secret));
        jwtUtil.init();
        logger = (Logger) LoggerFactory.getLogger(JwtUtil.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    @Test
    @DisplayName("만료된 토큰을 검증하면 실패하고 로그에는 토큰 원문이 남지 않는다")
    void expiredTokenIsRejectedWithoutLoggingToken() {
        // given
        Date past = new Date(System.currentTimeMillis() - 60_000L);
        String expired = Jwts.builder()
                .setSubject("7")
                .claim("role", "STAFF")
                .setIssuedAt(new Date(past.getTime() - 60_000L))
                .setExpiration(past)
                .signWith(jwtUtil.getSigningKey(), SignatureAlgorithm.HS512)
                .compact();

        // when
        // then
        assertThatThrownBy(() -> jwtUtil.validateToken(expired))
                .isInstanceOf(CustomAuthenticationException.class);
        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(expired)
                .doesNotContain(expired.split("\\.")[1]));
    }

    @Test
    @DisplayName("형식이 틀린 토큰을 검증하면 실패하고 로그에는 토큰 원문이 남지 않는다")
    void malformedTokenIsRejectedWithoutLoggingToken() {
        // given
        String malformed = "eyJhbGciOiJIUzUxMiJ9.bm90LWpzb24tcGF5bG9hZA.c2lnbmF0dXJl";

        // when
        // then
        assertThatThrownBy(() -> jwtUtil.validateToken(malformed))
                .isInstanceOf(CustomAuthenticationException.class);
        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(malformed)
                .doesNotContain("bm90LWpzb24tcGF5bG9hZA"));
    }

    @Test
    @DisplayName("다른 키로 서명된 토큰을 검증하면 실패하고 로그에는 토큰 원문이 남지 않는다")
    void foreignSignedTokenIsRejectedWithoutLoggingToken() {
        // given
        byte[] other = new byte[64];
        new SecureRandom().nextBytes(other);
        JwtUtil otherUtil = new JwtUtil();
        ReflectionTestUtils.setField(otherUtil, "secret", Base64.getEncoder().encodeToString(other));
        otherUtil.init();
        String forged = otherUtil.generateAccessToken(7L, "ADMIN").getValue();

        // when
        // then
        assertThatThrownBy(() -> jwtUtil.validateToken(forged))
                .isInstanceOf(CustomAuthenticationException.class);
        assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(forged)
                .doesNotContain(forged.split("\\.")[1]));
    }
}
