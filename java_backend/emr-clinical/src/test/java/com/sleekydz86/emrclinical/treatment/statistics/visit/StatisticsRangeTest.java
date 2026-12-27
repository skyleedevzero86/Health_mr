package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatisticsRangeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

    @Test
    @DisplayName("일별은 09시부터 18시까지 한 시간씩 아홉 줄이다")
    void dailyHasNineHours() {
        // given
        // when
        StatisticsRange range = StatisticsRange.of(StatisticsUnit.DAILY, TODAY, TODAY, TODAY);

        // then
        assertThat(range.buckets()).hasSize(9).containsEntry(9, "09:00 ~ 10:00").containsEntry(17, "17:00 ~ 18:00")
                .doesNotContainKeys(8, 18);
        assertThat(range.text()).isEqualTo("2026-12-27 09:00 ~ 18:00");
    }

    @Test
    @DisplayName("이번 달은 오늘까지만 날짜마다 한 줄이고 지난달은 한 달 전체다")
    void monthlyStopsAtToday() {
        // given
        // when
        StatisticsRange thisMonth = StatisticsRange.of(StatisticsUnit.MONTHLY, TODAY.withDayOfMonth(1), LocalDate.of(2026, 12, 31), TODAY);
        StatisticsRange lastMonth = StatisticsRange.of(StatisticsUnit.MONTHLY, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), TODAY);

        // then
        assertThat(thisMonth.buckets().values()).hasSize(27).startsWith("12월 1일").endsWith("12월 27일");
        assertThat(thisMonth.lastDay()).isEqualTo(TODAY);
        assertThat(thisMonth.end()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(lastMonth.buckets().values()).hasSize(30).startsWith("11월 1일").endsWith("11월 30일");
    }

    @Test
    @DisplayName("연도 전체는 이번 달까지 달마다 한 줄이고 달이 바뀌는 기간별도 날짜를 잇는다")
    void yearlyAndPeriodBuckets() {
        // given
        // when
        StatisticsRange year = StatisticsRange.of(StatisticsUnit.YEARLY, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                LocalDate.of(2026, 3, 5));
        StatisticsRange week = StatisticsRange.of(StatisticsUnit.PERIOD, LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 4), TODAY);

        // then
        assertThat(year.buckets().values()).containsExactly("1월", "2월", "3월");
        assertThat(week.buckets().values()).containsExactly("11월 28일", "11월 29일", "11월 30일", "12월 1일", "12월 2일", "12월 3일", "12월 4일");
    }

    @ParameterizedTest(name = "{0} {1} ~ {2}")
    @CsvSource({
            "DAILY,2026-12-26,2026-12-27",
            "PERIOD,2026-12-20,2026-12-27",
            "MONTHLY,2026-12-01,2026-12-27",
            "MONTHLY,2026-12-15,2027-01-14",
            "YEARLY,2026-01-01,2026-11-30",
            "YEARLY,2026-02-01,2027-01-31",
            "PERIOD,2026-12-27,2026-12-26",
            "DAILY,2026-12-28,2026-12-28",
            "PERIOD,,2026-12-27",
            "PERIOD,2026-12-27,"
    })
    @DisplayName("단위에 맞지 않거나 거꾸로거나 비었거나 오지 않은 날에 시작하면 받지 않는다")
    void refusesWrongRanges(StatisticsUnit unit, LocalDate start, LocalDate end) {
        // given
        // when
        // then
        assertThatThrownBy(() -> StatisticsRange.of(unit, start, end, TODAY)).isInstanceOf(ValidationException.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "daily", "WEEKLY"})
    @DisplayName("모르는 기간 단위는 받지 않는다")
    void refusesUnknownUnit(String unit) {
        // given
        // when
        // then
        assertThatThrownBy(() -> StatisticsUnit.of(unit)).isInstanceOf(ValidationException.class);
    }
}
