package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatisticsLoadMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    @SuppressWarnings("unchecked")
    private final Supplier<StatisticsLoadState> source = mock(Supplier.class);
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };
    private Instant now = Instant.ofEpochSecond(1_000);

    @BeforeEach
    void bind() {
        new StatisticsLoadMetrics(source, waiting::add, clock).bindTo(registry);
    }

    @Test
    @DisplayName("이력을 읽는 동안 지표 수집을 붙잡지 않고 읽은 뒤에 지연과 실패 수를 내보내며 자주 묻지 않는다")
    void readsInBackground() {
        // given
        when(source.get()).thenReturn(new StatisticsLoadState(940, 2));

        // when
        double before = value("emr.statistics.load.delay");
        waiting.remove().run();
        double delay = value("emr.statistics.load.delay");
        double failures = value("emr.statistics.load.failures");

        // then
        assertThat(before).isNaN();
        assertThat(delay).isEqualTo(60);
        assertThat(failures).isEqualTo(2);
        assertThat(value("emr.statistics.load.readable")).isEqualTo(1);
        assertThat(waiting).isEmpty();
        verify(source, times(1)).get();
    }

    @Test
    @DisplayName("이력을 읽지 못하면 옛 값을 정상처럼 두지 않고 비우며 되살아나면 다시 채운다")
    void clearsWhenUnreadable() {
        // given
        when(source.get()).thenReturn(new StatisticsLoadState(940, 0)).thenThrow(new IllegalStateException("끊김"))
                .thenReturn(new StatisticsLoadState(1_050, 1));
        value("emr.statistics.load.delay");
        waiting.remove().run();

        // when
        later();
        double readable = value("emr.statistics.load.readable");
        double delay = value("emr.statistics.load.delay");
        later();

        // then
        assertThat(readable).isZero();
        assertThat(delay).isNaN();
        assertThat(value("emr.statistics.load.delay")).isEqualTo(12);
        assertThat(value("emr.statistics.load.readable")).isEqualTo(1);
    }

    @Test
    @DisplayName("한 번도 성공한 적이 없으면 지연을 0 으로 꾸미지 않는다")
    void neverLoaded() {
        // given
        when(source.get()).thenReturn(new StatisticsLoadState(0, 3));

        // when
        value("emr.statistics.load.delay");
        waiting.remove().run();

        // then
        assertThat(value("emr.statistics.load.delay")).isNaN();
        assertThat(value("emr.statistics.load.failures")).isEqualTo(3);
    }

    private void later() {
        now = now.plusSeconds(31);
        value("emr.statistics.load.delay");
        waiting.remove().run();
    }

    private double value(String name) {
        return registry.get(name).gauge().value();
    }
}
