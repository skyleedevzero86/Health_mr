package com.sleekydz86.core.security.encryption;

import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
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
        converter = new PassportEncryptedConverter(encryption);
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
    @DisplayName("손상된 여권번호는 저장된 값을 돌려주거나 로그에 남기지 않고 해독 불가로만 읽으며 그 표시는 저장하지 못한다")
    void marksDamagedValueWithoutExposingIt(CapturedOutput output) {
        // given
        String plainLookingValue = "M12345678";
        String damaged = converter.convertToDatabaseColumn(plainLookingValue).substring(0, 20);

        // when
        String plain = converter.convertToEntityAttribute(plainLookingValue);
        String truncated = converter.convertToEntityAttribute(damaged);
        String notBase64 = converter.convertToEntityAttribute("손상된-암호문");
        Throwable saved = catchThrowable(() -> converter.convertToDatabaseColumn(plain));

        // then
        assertThat(java.util.List.of(plain, truncated, notBase64)).allMatch(UnreadableValue::is);
        assertThat(saved).isInstanceOf(IllegalStateException.class);
        assertThat(output.getAll()).contains("해독 불가로 표시").doesNotContain(plainLookingValue, damaged, "손상된-암호문");
    }

    @Test
    @DisplayName("암호화 키가 없거나 길이가 틀리면 한 칸의 손상으로 보지 않고 실패한다")
    void missingKeyIsSystemFailure() {
        // given
        String stored = converter.convertToDatabaseColumn("M12345678");

        for (String key : new String[]{"", "c2hvcnQ="}) {
            // when
            ReflectionTestUtils.setField(encryption, "secretKeyString", key);
            Throwable thrown = catchThrowable(() -> converter.convertToEntityAttribute(stored));

            // then
            assertThat(thrown).isInstanceOf(IllegalStateException.class);
        }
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
