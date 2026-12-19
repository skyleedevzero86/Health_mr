package com.sleekydz86.core.security.jwt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class JwtUtilRefreshInstitutionTest {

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
    @DisplayName("토큰 쌍을 만들면 갱신 토큰에도 접근 토큰과 같은 현재 기관이 서명되어 실린다")
    void refreshTokenCarriesSameInstitutionAsAccessToken() {
        // given
        TokenPair pair = jwtUtil.generateTokenPair(7L, "STAFF", "T003");

        // when
        var parsedRefresh = jwtUtil.parseRefreshToken(pair.getRefreshToken().getValue());
        var parsedAccess = jwtUtil.parseAccessToken(pair.getAccessToken().getValue());

        // then
        assertThat(parsedRefresh.getInttCd()).isEqualTo("T003");
        assertThat(parsedAccess.getInttCd()).isEqualTo("T003");
    }

    @Test
    @DisplayName("기관 없이 만든 기존 형식 갱신 토큰은 해석해도 기관이 비어 있다")
    void legacyRefreshTokenHasNoInstitution() {
        // given
        String legacy = jwtUtil.generateRefreshToken(7L).getValue();

        // when
        var parsed = jwtUtil.parseRefreshToken(legacy);

        // then
        assertThat(parsed.getInttCd()).isNull();
    }

    @Test
    @DisplayName("ADMIN 처럼 기관 없이 만든 토큰 쌍의 갱신 토큰에는 기관 클레임이 없다")
    void pairWithoutInstitutionHasNoRefreshInstitution() {
        // given
        TokenPair pair = jwtUtil.generateTokenPair(9L, "ADMIN", null);

        // when
        var parsed = jwtUtil.parseRefreshToken(pair.getRefreshToken().getValue());

        // then
        assertThat(parsed.getInttCd()).isNull();
    }
}
