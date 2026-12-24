package com.sleekydz86.core.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisCommandTimeoutTest {

    @Test
    @DisplayName("연결은 받지만 답하지 않는 Redis 를 1분씩 기다리지 않고 정한 시간 안에 포기한다")
    void silentRedisIsGivenUp() throws Exception {
        // given
        var builder = LettuceClientConfiguration.builder();
        new RedisConfig().redisCommandTimeout(Duration.ofSeconds(1)).customize(builder);
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            LettuceConnectionFactory factory = new LettuceConnectionFactory(
                    new RedisStandaloneConfiguration("127.0.0.1", silent.getLocalPort()), builder.build());
            factory.afterPropertiesSet();
            factory.start();
            long started = System.nanoTime();

            // when
            assertThatThrownBy(() -> new StringRedisTemplate(factory).opsForValue().get("key"))
                    .isInstanceOf(DataAccessException.class);

            // then
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(8));
            factory.destroy();
        }
    }
}
