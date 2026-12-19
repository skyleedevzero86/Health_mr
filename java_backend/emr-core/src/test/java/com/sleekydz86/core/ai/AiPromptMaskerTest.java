package com.sleekydz86.core.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiPromptMaskerTest {

    private final AiPromptMasker masker = new AiPromptMasker();

    @Test
    @DisplayName("하이픈이 있거나 없는 주민번호를 가린다")
    void masksResidentNumber() {
        // given
        String text = "주민번호 900101-1234567 또는 9001011234567";

        // when
        String masked = masker.mask(text);

        // then
        assertThat(masked).doesNotContain("1234567").contains("[주민번호]");
    }

    @Test
    @DisplayName("휴대전화와 일반전화 번호를 가린다")
    void masksPhoneNumbers() {
        // given
        String text = "휴대전화 010-1234-5678 일반전화 02-123-4567";

        // when
        String masked = masker.mask(text);

        // then
        assertThat(masked).doesNotContain("1234-5678").doesNotContain("123-4567").contains("[연락처]");
    }

    @Test
    @DisplayName("여권번호와 이메일을 가린다")
    void masksPassportAndEmail() {
        // given
        String text = "여권 M12345678 메일 test.user@example.com";

        // when
        String masked = masker.mask(text);

        // then
        assertThat(masked).doesNotContain("M12345678").doesNotContain("example.com")
                .contains("[여권번호]").contains("[이메일]");
    }

    @Test
    @DisplayName("알려 준 환자 이름을 가린다")
    void masksKnownTerms() {
        // given
        String text = "홍길동 환자가 아스피린을 복용 중입니다";

        // when
        String masked = masker.mask(text, List.of("홍길동"));

        // then
        assertThat(masked).doesNotContain("홍길동").contains("아스피린");
    }

    @Test
    @DisplayName("약품명과 용량 같은 진료 내용은 그대로 둔다")
    void keepsClinicalContent() {
        // given
        String text = "와파린 5mg 하루 1회와 아스피린 100mg 병용 주의";

        // when
        String masked = masker.mask(text);

        // then
        assertThat(masked).isEqualTo(text);
    }

    @Test
    @DisplayName("null이면 빈 문자열을 돌려준다")
    void nullBecomesEmpty() {
        // given
        String text = null;

        // when
        String masked = masker.mask(text);

        // then
        assertThat(masked).isEmpty();
    }
}
