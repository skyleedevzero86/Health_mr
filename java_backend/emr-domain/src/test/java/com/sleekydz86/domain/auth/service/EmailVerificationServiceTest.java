package com.sleekydz86.domain.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class EmailVerificationServiceTest {

    private static final String CODE = "email_verification:doctor1";
    private static final String ATTEMPT = "email_verification_attempt:doctor1";

    private final RedisTemplate<String, String> redis = mock(RedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final com.sleekydz86.core.security.encryption.BlindIndexService blindIndex =
            mock(com.sleekydz86.core.security.encryption.BlindIndexService.class);
    private final EmailVerificationService service = new EmailVerificationService(redis, null, Runnable::run, blindIndex);

    @BeforeEach
    void prepare() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(ATTEMPT)).thenReturn(1L);
        when(values.get(CODE)).thenReturn("123456:old");
        when(redis.getExpire(ATTEMPT)).thenReturn(3000L);
        when(blindIndex.hmacEmail("old@example.com")).thenReturn("old");
        when(blindIndex.hmacEmail("new@example.com")).thenReturn("new");
    }

    @Test
    @DisplayName("같은 코드를 함께 읽었어도 코드를 지우는 데 성공한 요청만 통과한다")
    void onlyTheRequestThatRemovesTheCodePasses() {
        // given
        when(redis.delete(CODE)).thenReturn(true, false);

        // when
        boolean first = service.verifyCode("doctor1", "old@example.com", "123456");
        boolean second = service.verifyCode("doctor1", "old@example.com", "123456");

        // then
        assertThat(first).isTrue();
        assertThat(second).isFalse();
    }

    @Test
    @DisplayName("코드를 보낸 뒤 이메일이 바뀌었으면 숫자가 맞아도 통과하지 못하고 코드도 없어지지 않는다")
    void codeBelongsToTheEmailItWasSentTo() {
        // given
        when(redis.delete(CODE)).thenReturn(true);

        // when
        boolean passed = service.verifyCode("doctor1", "new@example.com", "123456");

        // then
        assertThat(passed).isFalse();
        verify(redis, never()).delete(CODE);
    }

    @Test
    @DisplayName("시도 횟수에 만료가 없으면 다시 걸어 영원히 막히지 않는다")
    void attemptCountAlwaysExpires() {
        // given
        when(redis.getExpire(ATTEMPT)).thenReturn(-1L);

        // when
        service.verifyCode("doctor1", "old@example.com", "000000");

        // then
        verify(redis).expire(ATTEMPT, Duration.ofHours(1));
    }

    @Test
    @DisplayName("만료가 남아 있으면 틀릴 때마다 막힌 시간이 늘어나지 않는다")
    void remainingExpiryIsKept() {
        // given

        // when
        service.verifyCode("doctor1", "old@example.com", "000000");

        // then
        verify(redis, never()).expire(any(), any(Duration.class));
    }
}
