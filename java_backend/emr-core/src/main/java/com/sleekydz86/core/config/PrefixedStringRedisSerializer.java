package com.sleekydz86.core.config;

import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

public class PrefixedStringRedisSerializer implements RedisSerializer<String> {

    public static final String PREFIX = "health-mr:";

    private final StringRedisSerializer delegate = new StringRedisSerializer();

    @Override
    public byte[] serialize(String value) {
        if (value == null) {
            return null;
        }
        return delegate.serialize(PREFIX + value);
    }

    @Override
    public String deserialize(byte[] bytes) {
        String value = delegate.deserialize(bytes);
        if (value == null) {
            return null;
        }
        return value.startsWith(PREFIX) ? value.substring(PREFIX.length()) : value;
    }
}
