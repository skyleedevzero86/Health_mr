package com.sleekydz86.core.ai;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.function.Supplier;

public class AiMetrics {

    private final MeterRegistry registry;

    public AiMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public MeterRegistry registry() {
        return registry;
    }

    public void request(AiTask task, String outcome, AiBlockReason reason) {
        Counter.builder("emr.ai.requests")
                .tag("task", task.name())
                .tag("outcome", outcome)
                .tag("reason", reason == null ? "NONE" : reason.name())
                .register(registry)
                .increment();
    }

    public void attempt(AiProvider provider, String result, long millis) {
        Timer.builder("emr.ai.attempts")
                .tag("provider", provider.name())
                .tag("result", result)
                .register(registry)
                .record(Duration.ofMillis(Math.max(0, millis)));
    }

    public void tokens(AiProvider provider, int inputTokens, int outputTokens) {
        Counter.builder("emr.ai.tokens").tag("provider", provider.name()).tag("type", "input")
                .register(registry).increment(Math.max(0, inputTokens));
        Counter.builder("emr.ai.tokens").tag("provider", provider.name()).tag("type", "output")
                .register(registry).increment(Math.max(0, outputTokens));
    }

    public void cost(AiProvider provider, BigDecimal won) {
        Counter.builder("emr.ai.cost.won").tag("provider", provider.name())
                .register(registry).increment(won == null ? 0 : won.doubleValue());
    }

    public void circuitGauge(AiProvider provider, Supplier<Number> state) {
        Gauge.builder("emr.ai.circuit.state", state).tag("provider", provider.name()).register(registry);
    }

    public void budgetGauge(String period, Supplier<Number> ratio) {
        Gauge.builder("emr.ai.budget.used.ratio", ratio).tag("period", period).register(registry);
    }
}
