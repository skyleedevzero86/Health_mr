package com.sleekydz86.domain.common.valueobject;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PasswordTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "Ab1!", "abcdefgh1!", "ABCDEFGH1!", "Abcdefgh!", "Abcdefgh1"})
    @DisplayName("규칙에 맞지 않는 비밀번호는 400으로 답할 검증 오류이고 메시지에 입력값이 없으며 암호화하지 않는다")
    void invalidPasswordIsValidationError(String plain) {
        // given
        PasswordEncoder encoder = mock(PasswordEncoder.class);

        // when
        Throwable thrown = catchThrowable(() -> Password.fromPlainText(plain, encoder));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        assertThat(((ValidationException) thrown).getErrorCode().getStatus()).isEqualTo(400);
        if (plain != null && !plain.isEmpty()) {
            assertThat(thrown.getMessage()).doesNotContain(plain);
        }
        verifyNoInteractions(encoder);
    }

    @Test
    @DisplayName("규칙에 맞는 비밀번호는 암호화한 값만 담는다")
    void validPasswordKeepsEncodedValue() {
        // given
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode("Abcdefg1!")).thenReturn("encoded");

        // when
        Password password = Password.fromPlainText("Abcdefg1!", encoder);

        // then
        assertThat(password.getEncryptedValue()).isEqualTo("encoded");
    }
}
