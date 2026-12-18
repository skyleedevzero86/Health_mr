package com.sleekydz86.core.security.jwt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JwtUtilTokenUniquenessTest {

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        byte[] secret = new byte[64];
        new SecureRandom().nextBytes(secret);
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", Base64.getEncoder().encodeToString(secret));
        jwtUtil.init();
    }

    @Test
    @DisplayName("같은 사용자에게 같은 순간 연달아 발급한 갱신 토큰은 모두 서로 다르다")
    void refreshTokensIssuedInSameSecondAreDistinct() {
        // given
        Set<String> issued = new HashSet<>();

        // when
        for (int i = 0; i < 20; i++) {
            issued.add(jwtUtil.generateRefreshToken(7L).getValue());
        }

        // then
        assertThat(issued).hasSize(20);
    }

    @Test
    @DisplayName("같은 사용자와 역할로 같은 순간 연달아 발급한 접근 토큰도 모두 서로 다르다")
    void accessTokensIssuedInSameSecondAreDistinct() {
        // given
        Set<String> issued = new HashSet<>();

        // when
        for (int i = 0; i < 20; i++) {
            issued.add(jwtUtil.generateAccessToken(7L, "STAFF", "T001").getValue());
        }

        // then
        assertThat(issued).hasSize(20);
    }

    @Test
    @DisplayName("고유 식별자를 넣어도 발급한 토큰은 그대로 검증되고 사용자와 역할을 읽을 수 있다")
    void tokensWithIdStillParse() {
        // given
        String access = jwtUtil.generateAccessToken(7L, "STAFF", "T001").getValue();
        String refresh = jwtUtil.generateRefreshToken(7L).getValue();

        // when
        var parsedAccess = jwtUtil.parseAccessToken(access);
        var parsedRefresh = jwtUtil.parseRefreshToken(refresh);

        // then
        assertThat(parsedAccess.getUserId()).isEqualTo(7L);
        assertThat(parsedAccess.getRole()).isEqualTo("STAFF");
        assertThat(parsedRefresh.getUserId()).isEqualTo(7L);
    }
}
