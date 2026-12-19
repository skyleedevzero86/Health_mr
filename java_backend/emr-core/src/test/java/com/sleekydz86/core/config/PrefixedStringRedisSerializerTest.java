package com.sleekydz86.core.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PrefixedStringRedisSerializerTest {

    private final PrefixedStringRedisSerializer serializer = new PrefixedStringRedisSerializer();

    @Test
    @DisplayName("저장할 때 health-mr 접두사가 붙고 읽을 때 빠진다")
    void serializeAddsPrefixAndDeserializeRemovesIt() {
        // given
        String key = "blacklist:token-1";

        // when
        byte[] stored = serializer.serialize(key);
        String restored = serializer.deserialize(stored);

        // then
        assertThat(new String(stored, StandardCharsets.UTF_8)).isEqualTo("health-mr:blacklist:token-1");
        assertThat(restored).isEqualTo(key);
    }

    @Test
    @DisplayName("접두사가 없는 다른 서비스 키는 읽을 때 그대로 둔다")
    void unprefixedKeyIsReturnedUnchanged() {
        // given
        byte[] foreign = "aibo:auth:perm-version:3".getBytes(StandardCharsets.UTF_8);

        // when
        String value = serializer.deserialize(foreign);

        // then
        assertThat(value).isEqualTo("aibo:auth:perm-version:3");
    }

    @Test
    @DisplayName("null은 null로 통과한다")
    void nullPassesThrough() {
        // given / when / then
        assertThat(serializer.serialize(null)).isNull();
        assertThat(serializer.deserialize(null)).isNull();
    }
}
