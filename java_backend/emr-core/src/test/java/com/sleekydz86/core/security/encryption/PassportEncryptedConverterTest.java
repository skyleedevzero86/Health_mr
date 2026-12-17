package com.sleekydz86.core.security.encryption;

import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PassportEncryptedConverterTest {

    private PassportEncryptedConverter converter;
    private EncryptionService encryption;
    private KeyIntegrityGuard guard;

    @BeforeEach
    void setUp() {
        guard = new KeyIntegrityGuard();
        encryption = new EncryptionService();
        ReflectionTestUtils.setField(encryption, "secretKeyString", EncryptionService.generateSecretKey());
        ReflectionTestUtils.setField(encryption, "keyIntegrityGuard", guard);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(EncryptionService.class)).thenReturn(encryption);
        converter = new PassportEncryptedConverter();
        converter.setApplicationContext(context);
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.VERIFIED);
    }

    @Test
    @DisplayName("여권번호는 암호화해서 저장하고 읽을 때 원문으로 복호화한다")
    void roundTrips() {
        // given
        String passport = "M12345678";

        // when
        String stored = converter.convertToDatabaseColumn(passport);
        String read = converter.convertToEntityAttribute(stored);

        // then
        assertThat(stored).isNotEqualTo(passport).doesNotContain(passport);
        assertThat(read).isEqualTo(passport);
    }

    @Test
    @DisplayName("비었거나 null인 값은 그대로 둔다")
    void passesThroughNullAndEmpty() {
        // given
        String empty = "";

        // when
        String storedNull = converter.convertToDatabaseColumn(null);
        String storedEmpty = converter.convertToDatabaseColumn(empty);

        // then
        assertThat(storedNull).isNull();
        assertThat(storedEmpty).isEmpty();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
        assertThat(converter.convertToEntityAttribute("")).isEmpty();
    }

    @Test
    @DisplayName("복호화에 실패하면 DB 값을 돌려주지 않고 예외를 낸다")
    void failsInsteadOfReturningRawValue() {
        // given
        String plainLookingValue = "M12345678";
        String damaged = converter.convertToDatabaseColumn("M12345678").substring(0, 20);

        // when
        Throwable plain = catchThrowable(() -> converter.convertToEntityAttribute(plainLookingValue));
        Throwable truncated = catchThrowable(() -> converter.convertToEntityAttribute(damaged));

        // then
        assertThat(plain).isInstanceOf(RuntimeException.class);
        assertThat(truncated).isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("한 글자 3바이트 문자 50자도 암호문은 240자 이내이고 원문으로 돌아온다")
    void fiftyThreeByteCharactersFitWithinTwoHundredFortyCharacters() {
        // given
        String passport = "가".repeat(50);

        // when
        String stored = converter.convertToDatabaseColumn(passport);

        // then
        assertThat(passport.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(150);
        assertThat(stored.length()).isLessThanOrEqualTo(240);
        assertThat(converter.convertToEntityAttribute(stored)).isEqualTo(passport);
    }

    @Test
    @DisplayName("자바 길이 50 안에서 4바이트 문자는 25개뿐이라 UTF-8 바이트는 100을 넘지 않는다")
    void javaLengthFiftyBoundsFourByteCharacters() {
        // given
        String passport = "\uD83D\uDE00".repeat(25);

        // when
        String stored = converter.convertToDatabaseColumn(passport);

        // then
        assertThat(passport.length()).isEqualTo(50);
        assertThat(passport.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(100);
        assertThat(stored.length()).isLessThanOrEqualTo(240);
        assertThat(converter.convertToEntityAttribute(stored)).isEqualTo(passport);
    }

    @Test
    @DisplayName("키 검증 차단 상태에서는 읽기와 쓰기 모두 예외로 막힌다")
    void blockedStateRejectsReadAndWrite() {
        // given
        String stored = converter.convertToDatabaseColumn("M12345678");
        ReflectionTestUtils.invokeMethod(guard, "update", KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);

        // when
        Throwable read = catchThrowable(() -> converter.convertToEntityAttribute(stored));
        Throwable write = catchThrowable(() -> converter.convertToDatabaseColumn("M12345678"));

        // then
        assertThat(read).isInstanceOf(KeyIntegrityException.class);
        assertThat(write).isInstanceOf(KeyIntegrityException.class);
    }
}
