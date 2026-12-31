package com.sleekydz86.core.logging;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    @DisplayName("날짜가 틀리게 적힌 주민번호도 하이픈이 있으면 가린다")
    void masksMistypedRrn() {
        // given
        String message = "입력 901350-1234567 문서 20261230-1234567";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo("입력 [MASKED_RRN] 문서 20261230-1234567");
    }

    @ParameterizedTest
    @ValueSource(strings = {"주민번호 ", "주민등록번호는 ", "주민번호=", "rrn=", "patientRrn: ", "\"patientRrn\":\"", "patient_rrn='", "JUMIN[",
            "주민번호를 ", "주민번호로 ", "주민번호의 값 ", "주민 번호: ", "주민 등록 번호 "})
    @DisplayName("주민번호라는 표시가 붙은 13자리는 날짜가 틀리고 하이픈이 없어도 가린다")
    void masksLabelledRrnWithoutCheckingDate(String label) {
        for (String number : new String[]{"0013001234567", "9001321234567", "001300 1234567", "001300-1234567", "001300 - 1234567", "9001019234567"}) {
            // when
            String masked = SensitiveValueMaskingConverter.mask("입력 " + label + number + " 끝");

            // then
            assertThat(masked).isEqualTo("입력 " + label + "[MASKED_RRN] 끝");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"거래번호 1765900123456", "주문번호 20261230-1234567", "주문번호 2026123000123", "증명서 DC-20261230-0001",
            "금액 1234567 건수 123456", "계좌 123456-12-123456", "대상 1300123456789", "번호 00130012345678", "주민번호 검사 시각 1765900123456",
            "주민번호 00130012345678", "2026-12-30 09:30:00.123456"})
    @DisplayName("거래번호와 주문번호와 금액과 시각은 주민번호로 보지 않는다")
    void keepsBusinessNumbers(String message) {
        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo(message);
    }

    @Test
    @DisplayName("휴대전화는 하이픈이 있거나 없거나 가리고 모양이 비슷한 긴 번호는 그대로 둔다")
    void masksMobilePhone() {
        // given
        String message = "전화 010-1234-5678 숫자 01012345678 옛번호 011-123-4567 접수 2013123456789 생일꼴 2010123456789 추적 a01012345678b";

        // when
        String masked = SensitiveValueMaskingConverter.mask(message);

        // then
        assertThat(masked).isEqualTo("전화 [MASKED_PHONE] 숫자 [MASKED_PHONE] 옛번호 [MASKED_PHONE] 접수 2013123456789 생일꼴 [MASKED_RRN] 추적 a01012345678b");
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
