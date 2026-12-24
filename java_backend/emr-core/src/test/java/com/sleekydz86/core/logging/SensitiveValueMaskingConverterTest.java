package com.sleekydz86.core.logging;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveValueMaskingConverterTest {

    private static final String HASH = "2b48a055e266a5e32ec39da191abcc2aaac4d82753bd15f3d85b4f0257325e27";

    @Test
    @DisplayName("64자리 해시와 하이픈이 있거나 없는 주민번호를 가린다")
    void masksHashAndRrn() {
        // given
        String message = "Duplicate entry '" + HASH + "' rrn 900101-1234567 digits 9001011234567 end";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked)
                .doesNotContain(HASH)
                .doesNotContain("900101-1234567")
                .doesNotContain("9001011234567")
                .contains("Duplicate entry")
                .contains("end");
    }

    @Test
    @DisplayName("환자 번호와 밀리초 시각과 UUID와 더 긴 16진수는 가리지 않는다")
    void keepsOrdinaryNumbers() {
        // given
        String message = "patientNo 12345678 at 1765900123456 trace 123e4567-e89b-12d3-a456-426614174000 sha512 "
                + HASH + HASH;

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo(message);
    }

    @Test
    @DisplayName("빈 메시지는 그대로 둔다")
    void keepsNull() {
        // when
        String masked = SensitiveValueMaskingConverter.mask(null);

        // then
        assertThat(masked).isNull();
    }

    @Test
    @DisplayName("접근 토큰과 갱신 토큰 형식의 JWT 를 가린다")
    void masksJwt() {
        // given
        String jwt = "eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiI3Iiwicm9sZSI6IlNUQUZGIn0.c2lnbmF0dXJlLXBhcnQtZm9yLXRlc3Q";
        String message = "refresh failed token=" + jwt + " Bearer " + jwt + " end";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked)
                .doesNotContain(jwt)
                .doesNotContain("eyJzdWIiOiI3Iiwicm9sZSI6IlNUQUZGIn0")
                .contains("[MASKED_JWT]")
                .contains("refresh failed token=")
                .contains("end");
    }

    @Test
    @DisplayName("점이 없는 일반 문자열과 짧은 eyJ 시작 단어는 JWT 로 보지 않는다")
    void doesNotMaskNonJwt() {
        // given
        String message = "eyJabc plain.text.value user=eyJ version 1.2.3";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo(message);
    }

    @Test
    @DisplayName("이메일 주소를 가리고 주소가 아닌 골뱅이 문자열은 그대로 둔다")
    void masksEmail() {
        // given
        String message = "550 <hana.kim+a@mail.example.co.kr> refused, bean@4f2a retry@2 end";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo("550 <[MASKED_EMAIL]> refused, bean@4f2a retry@2 end");
    }
}
