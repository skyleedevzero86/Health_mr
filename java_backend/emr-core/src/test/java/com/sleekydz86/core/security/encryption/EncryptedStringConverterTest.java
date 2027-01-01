package com.sleekydz86.core.security.encryption;

import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptedStringConverterTest {

    private final KeyIntegrityGuard guard = new KeyIntegrityGuard();
    private final EncryptionService encryption = new EncryptionService();
    private final EncryptedStringConverter converter = new EncryptedStringConverter(encryption);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(encryption, "secretKeyString", EncryptionService.generateSecretKey());
        ReflectionTestUtils.setField(encryption, "keyIntegrityGuard", guard);
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.VERIFIED);
    }

    @Test
    @DisplayName("정상 암호문은 원문으로 읽고 빈 값은 그대로 둔다")
    void roundTrips() {
        // given
        String stored = converter.convertToDatabaseColumn("010-9000-0001");

        // when
        String read = converter.convertToEntityAttribute(stored);

        // then
        assertThat(stored).doesNotContain("9000");
        assertThat(read).isEqualTo("010-9000-0001");
        assertThat(converter.convertToEntityAttribute(null)).isNull();
        assertThat(converter.convertToEntityAttribute("")).isEmpty();
    }

    @Test
    @DisplayName("해독하지 못한 값은 저장된 암호문 대신 해독 불가로 읽고 그 표시는 다시 저장하지 못한다")
    void damagedValueIsMarkedAndNeverSaved() {
        // given
        String damaged = converter.convertToDatabaseColumn("010-9000-0001").substring(0, 20);

        // when
        String read = converter.convertToEntityAttribute(damaged);

        // then
        assertThat(read).startsWith("해독 불가").doesNotContain(damaged);
        assertThat(UnreadableValue.is(read)).isTrue();
        assertThat(UnreadableValue.is("해독 불가")).as("사람이 적은 같은 글자는 표시가 아님").isFalse();
        assertThatThrownBy(() -> converter.convertToDatabaseColumn(read)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("키 검증이 막힌 상태는 해독 불가로 바꾸지 않고 그대로 막는다")
    void blockedKeyStillFails() {
        // given
        String stored = converter.convertToDatabaseColumn("010-9000-0001");
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);

        // when
        // then
        assertThatThrownBy(() -> converter.convertToEntityAttribute(stored)).isInstanceOf(KeyIntegrityException.class);
    }
}
