package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

@Slf4j
public class StatisticsLoadMetrics implements MeterBinder {

    static final Duration REFRESH = Duration.ofSeconds(30);

    private final Supplier<StatisticsLoadState> source;
    private final Executor executor;
    private final Clock clock;
    private final AtomicBoolean reading = new AtomicBoolean();
    private volatile Instant asked = Instant.MIN;
    private volatile StatisticsLoadState latest;

    public StatisticsLoadMetrics(Supplier<StatisticsLoadState> source, Executor executor, Clock clock) {
        this.source = source;
        this.executor = executor;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        gauge(registry, "emr.statistics.load.delay", "마지막으로 성공한 통계 적재가 시작된 뒤 지난 시간",
                state -> state.lastSuccessAt() == 0 ? Double.NaN : Math.max(0, clock.instant().getEpochSecond() - state.lastSuccessAt()), "seconds");
        gauge(registry, "emr.statistics.load.failures", "최근 하루 동안 실패로 기록된 통계 적재 수", StatisticsLoadState::failures, null);
        Gauge.builder("emr.statistics.load.readable", this, metrics -> metrics.current() == null ? 0 : 1)
                .description("통계 적재 이력을 읽을 수 있으면 1").register(registry);
    }

    private void gauge(MeterRegistry registry, String name, String description, ToDoubleFunction<StatisticsLoadState> value, String unit) {
        Gauge.builder(name, this, metrics -> {
            StatisticsLoadState state = metrics.current();
            return state == null ? Double.NaN : value.applyAsDouble(state);
        }).description(description).baseUnit(unit).register(registry);
    }

    private StatisticsLoadState current() {
        Instant now = clock.instant();
        if (asked.plus(REFRESH).isBefore(now) && reading.compareAndSet(false, true)) {
            asked = now;
            try {
                executor.execute(this::refresh);
            } catch (RuntimeException e) {
                reading.set(false);
                latest = null;
            }
        }
        return latest;
    }

    private void refresh() {
        try {
            latest = source.get();
        } catch (RuntimeException e) {
            latest = null;
            log.warn("통계 적재 이력을 읽지 못해 지표를 비웁니다 {}", e.getClass().getSimpleName());
        } finally {
            reading.set(false);
        }
    }
}
