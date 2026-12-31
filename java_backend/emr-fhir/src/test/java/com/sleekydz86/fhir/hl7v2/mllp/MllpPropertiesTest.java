package com.sleekydz86.fhir.hl7v2.mllp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MllpPropertiesTest {

    private static final String HASH = "a".repeat(64);

    private static MllpProperties of(MllpProperties.Sender... senders) {
        return new MllpProperties(0, 1000, 5, 1000, List.of(senders));
    }

    @Test
    @DisplayName("보낼 수 있는 곳이 없거나 값이 빠지거나 이름이 겹치면 켜지지 않는다")
    void refusesIncompleteSettings() {
        // given
        MllpProperties.Sender good = new MllpProperties.Sender("LAB", "HANBIT", HASH, "T001", 1L);

        // when then
        assertThat(of(good).senders()).containsExactly(good);
        assertThatThrownBy(() -> new MllpProperties(0, 1000, 5, 1000, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> of(good, new MllpProperties.Sender("LAB", "HANBIT", "b".repeat(64), "T002", 2L)))
                .hasMessageContaining("겹칩니다");
        assertThatThrownBy(() -> of(good, new MllpProperties.Sender("lab", "HANBIT", "b".repeat(64), "T002", 2L)))
                .hasMessageContaining("겹칩니다");
        assertThatThrownBy(() -> new MllpProperties(null, 1000, 5, 1000, List.of(good))).hasMessageContaining("포트");
        for (MllpProperties.Sender bad : List.of(new MllpProperties.Sender("LAB^1", "HANBIT", HASH, "T001", 1L),
                new MllpProperties.Sender("LAB", "", HASH, "T001", 1L), new MllpProperties.Sender("LAB", "HANBIT", "plain-key", "T001", 1L),
                new MllpProperties.Sender("LAB", "HANBIT", HASH, "T001", null),
                new MllpProperties.Sender("LAB", "HANBIT", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "T001", 1L))) {
            assertThatThrownBy(() -> of(bad)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    @DisplayName("설정을 글로 바꿔도 열쇠 해시가 나오지 않는다")
    void hidesKeyHash() {
        // given when then
        assertThat(of(new MllpProperties.Sender("LAB", "HANBIT", HASH, "T001", 1L)).toString()).doesNotContain(HASH);
    }
}
