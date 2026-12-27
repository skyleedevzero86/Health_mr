package com.sleekydz86.core.file.document;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentPeriodTest {

    @ParameterizedTest(name = "{0} ~ {1} 은 {2}")
    @CsvSource({
            "2026-12-27,2026-12-27,일별",
            "2026-12-26,2026-12-27,기간별",
            "2026-12-21,2026-12-27,기간별",
            "2026-12-01,2026-12-31,월별",
            "2027-02-01,2027-02-28,월별"
    })
    @DisplayName("하루는 일별이고 7일까지는 기간별이고 한 달 전체는 월별이다")
    void namesPeriod(LocalDate start, LocalDate end, String expected) {
        // given
        // when
        DocumentPeriod period = DocumentPeriod.of(start, end);

        // then
        assertThat(period.name()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} ~ {1}")
    @CsvSource({
            "2026-12-20,2026-12-27",
            "2026-12-01,2026-12-30",
            "2026-11-15,2026-12-14",
            "2026-01-01,2026-12-31",
            "2026-12-27,2026-12-26",
            "2026-12-27,",
            ",2026-12-27"
    })
    @DisplayName("8일 이상이면서 한 달 전체가 아니거나 거꾸로거나 비어 있으면 받지 않는다")
    void refusesOtherPeriods(LocalDate start, LocalDate end) {
        // given
        // when
        // then
        assertThatThrownBy(() -> DocumentPeriod.of(start, end)).isInstanceOf(ValidationException.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "xls", "XLSX", "exe"})
    @DisplayName("네 형식이 아니면 받지 않는다")
    void refusesOtherFormats(String format) {
        // given
        // when
        // then
        assertThatThrownBy(() -> DocumentFormat.of(format)).isInstanceOf(ValidationException.class);
    }
}
