package com.sleekydz86.core.security.keycheck;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.KeyCheckCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KeyIntegrityGuardTest {

    private KeyIntegrityGuard guard;
    private EncryptionService encryption;
    private BlindIndexService blindIndex;

    @BeforeEach
    void setUp() {
        guard = new KeyIntegrityGuard();
        encryption = new EncryptionService();
        ReflectionTestUtils.setField(encryption, "secretKeyString", EncryptionService.generateSecretKey());
        ReflectionTestUtils.setField(encryption, "keyIntegrityGuard", guard);
        blindIndex = new BlindIndexService("hmac-key-good");
        ReflectionTestUtils.setField(blindIndex, "keyIntegrityGuard", guard);
    }

    @Test
    @DisplayName("검증 전에는 업무용 암호화와 복호화와 해시 계산이 모두 차단된다")
    void blocksEverythingBeforeVerification() {
        // given
        assertThat(guard.state()).isEqualTo(KeyIntegrityState.UNVERIFIED);

        // when
        Throwable encrypt = catchThrowable(() -> encryption.encrypt("900101-1234567"));
        Throwable decrypt = catchThrowable(() -> encryption.decrypt("AAAA"));
        Throwable tryDecrypt = catchThrowable(() -> encryption.tryDecrypt("AAAA"));
        Throwable hmac = catchThrowable(() -> blindIndex.hmacRrn("900101-1234567"));

        // then
        assertThat(encrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(decrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(tryDecrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(hmac).isInstanceOf(KeyIntegrityException.class);
    }

    @Test
    @DisplayName("검증 전이어도 키 확인용 고정 문구 처리는 동작하고 업무 값의 원문은 돌려주지 않는다")
    void keyCheckCodecWorksBeforeVerification() {
        // given
        KeyCheckCodec codec = new KeyCheckCodec(encryption, blindIndex);

        // when
        String encryptedLabel = codec.encryptedLabel();
        String labelHmac = codec.labelHmac();

        // then
        assertThat(codec.labelDecrypts(encryptedLabel)).isTrue();
        assertThat(codec.labelHmacMatches(labelHmac)).isTrue();
        assertThat(codec.decrypts("복호화-안-되는-값")).isFalse();
        assertThat(guard.state()).isEqualTo(KeyIntegrityState.UNVERIFIED);
    }

    @Test
    @DisplayName("검증이 끝나 정상 상태가 되면 암호화와 해시 계산이 동작한다")
    void worksAfterVerification() {
        // given
        guard.update(KeyIntegrityState.VERIFIED);

        // when
        String cipher = encryption.encrypt("900101-1234567");

        // then
        assertThat(encryption.decrypt(cipher)).isEqualTo("900101-1234567");
        assertThat(encryption.tryDecrypt("복호화-안-되는-값")).isEmpty();
        assertThat(blindIndex.hmacRrn("900101-1234567")).hasSize(64);
    }

    @Test
    @DisplayName("암호화 키 불일치 상태에서는 암호화와 복호화가 차단되고 해시 계산은 허용된다")
    void encryptionMismatchBlocksEncryptionOnly() {
        // given
        guard.update(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);

        // when
        Throwable encrypt = catchThrowable(() -> encryption.encrypt("값"));
        Throwable decrypt = catchThrowable(() -> encryption.decrypt("AAAA"));

        // then
        assertThat(encrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(decrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(blindIndex.hmacRrn("900101-1234567")).hasSize(64);
    }

    @Test
    @DisplayName("해시 키 불일치 상태에서는 해시 계산이 차단되고 암호화는 허용된다")
    void hmacMismatchBlocksHmacOnly() {
        // given
        guard.update(KeyIntegrityState.HMAC_KEY_MISMATCH);

        // when
        Throwable hmac = catchThrowable(() -> blindIndex.hmacRrn("900101-1234567"));

        // then
        assertThat(hmac).isInstanceOf(KeyIntegrityException.class);
        assertThat(encryption.encrypt("값")).isNotBlank();
    }

    @Test
    @DisplayName("확인 행이 없는 상태에서는 암호화와 해시 계산이 모두 차단된다")
    void missingRowBlocksBoth() {
        // given
        guard.update(KeyIntegrityState.CHECK_ROW_MISSING);

        // when
        Throwable encrypt = catchThrowable(() -> encryption.encrypt("값"));
        Throwable hmac = catchThrowable(() -> blindIndex.hmacPhone("010-1234-5678"));

        // then
        assertThat(encrypt).isInstanceOf(KeyIntegrityException.class);
        assertThat(hmac).isInstanceOf(KeyIntegrityException.class);
    }

    @Test
    @DisplayName("차단 상태에서 변환기는 DB 값을 정상 조회 결과처럼 돌려주지 않고 예외를 낸다")
    void converterDoesNotReturnRawValueWhenBlocked() {
        // given
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(EncryptionService.class)).thenReturn(encryption);
        EncryptedStringConverter converter = new EncryptedStringConverter();
        converter.setApplicationContext(context);
        guard.update(KeyIntegrityState.BOTH_KEYS_MISMATCH);

        // when
        Throwable read = catchThrowable(() -> converter.convertToEntityAttribute("저장된-암호문"));
        Throwable write = catchThrowable(() -> converter.convertToDatabaseColumn("평문"));

        // then
        assertThat(read).isInstanceOf(KeyIntegrityException.class);
        assertThat(write).isNotNull();
    }

    @Test
    @DisplayName("차단 상태가 아닐 때 변환기의 기존 동작은 그대로다")
    void converterKeepsExistingBehaviorWhenNotBlocked() {
        // given
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(EncryptionService.class)).thenReturn(encryption);
        EncryptedStringConverter converter = new EncryptedStringConverter();
        converter.setApplicationContext(context);
        guard.update(KeyIntegrityState.VERIFIED);

        // when
        String roundTrip = converter.convertToEntityAttribute(converter.convertToDatabaseColumn("평문"));
        String raw = converter.convertToEntityAttribute("복호화-안-되는-값");

        // then
        assertThat(roundTrip).isEqualTo("평문");
        assertThat(raw).isEqualTo("복호화-안-되는-값");
    }
}
