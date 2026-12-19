package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.security.jwt.JwtUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {
    @Mock RedisTemplate<String, String> redisTemplate;
    @Mock ValueOperations<String, String> valueOperations;
    @Mock JwtUtil jwtUtil;
    @InjectMocks RefreshTokenService refreshTokenService;

    @Test
    @DisplayName("갱신 토큰 소비는 저장소에서 꺼내면서 지우는 한 번의 동작으로 한다")
    void consumeUsesAtomicGetAndDelete() {
        // given
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.getAndDelete("refresh_token:tok")).thenReturn("7");

        // when
        Long userId = refreshTokenService.consumeRefreshToken("tok");

        // then
        assertThat(userId).isEqualTo(7L);
        verify(valueOperations).getAndDelete("refresh_token:tok");
        verify(valueOperations, never()).get(anyString());
    }

    @Test
    @DisplayName("이미 소비된 갱신 토큰은 다시 꺼낼 수 없다")
    void consumedTokenReturnsNull() {
        // given
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.getAndDelete("refresh_token:tok")).thenReturn(null);

        // when
        Long userId = refreshTokenService.consumeRefreshToken("tok");

        // then
        assertThat(userId).isNull();
    }

    @Test
    @DisplayName("로그아웃 폐기는 그 사용자의 갱신 토큰일 때만 지운다")
    void revokeOnlyOwnToken() {
        // given
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("refresh_token:other")).thenReturn("8");

        // when
        refreshTokenService.revokeRefreshToken(7L, "other");

        // then
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("로그아웃 폐기는 그 세션 토큰을 지우고 최신 토큰 표시가 같을 때만 함께 지운다")
    void revokeOwnTokenAndMatchingUserKey() {
        // given
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("refresh_token:mine")).thenReturn("7");
        when(valueOperations.get("user_token:7")).thenReturn("newer");

        // when
        refreshTokenService.revokeRefreshToken(7L, "mine");

        // then
        verify(redisTemplate).delete("refresh_token:mine");
        verify(redisTemplate, never()).delete("user_token:7");
    }
}
