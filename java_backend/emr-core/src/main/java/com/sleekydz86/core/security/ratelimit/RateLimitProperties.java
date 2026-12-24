package com.sleekydz86.core.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "rate-limit")
public record RateLimitProperties(
        @DefaultValue("300") int perUser,
        @DefaultValue("4800") int perInstitution,
        @DefaultValue("100") int perAddress,
        @DefaultValue("60") int loginPerAddress,
        @DefaultValue("300") int refreshPerAddress,
        @DefaultValue("60s") Duration window,
        @DefaultValue("500ms") Duration redisTimeout,
        @DefaultValue("10s") Duration redisRetry,
        @DefaultValue List<String> trustedProxies) {

    public RateLimitProperties {
        if (perUser < 1 || perInstitution < 1 || perAddress < 1 || loginPerAddress < 1 || refreshPerAddress < 1) {
            throw new IllegalArgumentException("요청 제한 건수는 1 이상이어야 합니다.");
        }
        if (window.toMillis() < 1000 || redisTimeout.toMillis() < 1 || redisRetry.toMillis() < 1) {
            throw new IllegalArgumentException("요청 제한 시간 설정이 너무 짧습니다.");
        }
    }
}
