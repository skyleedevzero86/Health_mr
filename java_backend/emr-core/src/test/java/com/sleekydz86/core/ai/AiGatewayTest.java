package com.sleekydz86.core.ai;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.ai.ops.AiPayloads;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class AiGatewayTest {

    private static final String SYNTHETIC_TEXT = "가상환자 김가명 혈압 측정 기록";

    private AiProperties properties;
    private InMemoryAiStores stores;
    private SimpleMeterRegistry registry;
    private Clock clock;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.getAnthropic().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getAnthropic().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getOpenai().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getOpenai().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getResilience().setRetryBackoff(Duration.ofMillis(10));
        properties.getResilience().setMinimumAttemptTime(Duration.ofMillis(50));
        stores = new InMemoryAiStores();
        registry = new SimpleMeterRegistry();
        clock = Clock.fixed(Instant.parse("2026-12-16T03:00:00Z"), ZoneOffset.UTC);
    }

    private AiGateway gateway(AiTextClient... clients) {
        Map<AiProvider, AiTextClient> map = new EnumMap<>(AiProvider.class);
        for (AiTextClient client : clients) {
            map.put(client.provider(), client);
        }
        return new AiGateway(map, properties, new AiDataPolicy(new AiPromptMasker()), stores, stores,
                new AiMetrics(registry), clock);
    }

    private static AiTextClient client(AiProvider provider, AtomicInteger calls, Supplier<AiResult> behavior) {
        return new AiTextClient() {
            @Override
            public AiProvider provider() {
                return provider;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                calls.incrementAndGet();
                return behavior.get();
            }
        };
    }

    private static Supplier<AiResult> answer(AiProvider provider, String text) {
        return () -> new AiResult(provider, text, 30, 5, 20, 10);
    }

    private static Supplier<AiResult> error(AiErrorKind kind, int status) {
        return () -> {
            throw new AiCallException(kind, status, "provider error");
        };
    }

    @Test
    @DisplayName("1차 모델이 성공하면 대체 모델은 호출하지 않고 비용이 정산된다")
    void primarySuccessSkipsFallback() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")),
                client(AiProvider.OPENAI, fallback, answer(AiProvider.OPENAI, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isTrue();
        assertThat(outcome.result().provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(primary.get()).isEqualTo(1);
        assertThat(fallback.get()).isZero();
        assertThat(stores.settled).containsExactly("SUCCESS");
        assertThat(stores.used).isPositive();
        assertThat(stores.reserved).isZero();
    }

    @Test
    @DisplayName("5xx 오류는 같은 모델에 한 번만 다시 시도하고 그다음 대체 모델로 한 번만 넘어간다")
    void serverErrorRetriesOnceThenSwitchesOnce() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, error(AiErrorKind.SERVER_ERROR, 529)),
                client(AiProvider.OPENAI, fallback, error(AiErrorKind.SERVER_ERROR, 500)));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isFalse();
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.ALL_PROVIDERS_FAILED);
        assertThat(primary.get()).isEqualTo(2);
        assertThat(fallback.get()).isEqualTo(2);
        assertThat(stores.reserved).isZero();
    }

    @Test
    @DisplayName("429 속도 제한은 한 번 다시 시도해서 성공할 수 있다")
    void rateLimitRetriedOnce() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, () -> {
            if (primary.get() == 1) {
                throw new AiCallException(AiErrorKind.RATE_LIMITED, 429, "rate");
            }
            return new AiResult(AiProvider.ANTHROPIC, "OK", 3, 1, 2, 1);
        }));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isTrue();
        assertThat(primary.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("요청 오류 4xx는 같은 모델에 다시 보내지 않고 대체 모델로 넘어간다")
    void clientErrorSwitchesWithoutRetry() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, error(AiErrorKind.CLIENT_ERROR, 400)),
                client(AiProvider.OPENAI, fallback, answer(AiProvider.OPENAI, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isTrue();
        assertThat(outcome.result().provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(primary.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("월 사용 한도 오류는 재시도하지 않고 다음 달 1일까지 그 제공사를 막는다")
    void spendLimitBlocksProviderUntilNextMonth() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, error(AiErrorKind.SPEND_LIMIT, 429)),
                client(AiProvider.OPENAI, fallback, answer(AiProvider.OPENAI, "OK")));

        // when
        AiCallOutcome first = gateway.complete(AiPayloads.healthProbe());
        AiCallOutcome second = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(first.result().provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(second.result().provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(primary.get()).isEqualTo(1);
        assertThat(gateway.spendBlockedUntil(AiProvider.ANTHROPIC))
                .contains(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(stores.blocked).contains(AiBlockReason.SPEND_LIMIT.name());
    }

    @Test
    @DisplayName("응답이 늦으면 전체 제한 시간 안에서 끊고 업무 쪽에는 빈 결과만 돌려준다")
    void slowResponseIsCutAtTotalTimeout() {
        // given
        properties.setTimeout(Duration.ofMillis(600));
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        Supplier<AiResult> slow = () -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new AiResult(AiProvider.ANTHROPIC, "late", 1, 5000);
        };
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, slow),
                client(AiProvider.OPENAI, fallback, slow));
        long started = System.nanoTime();

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        long millis = (System.nanoTime() - started) / 1_000_000;
        assertThat(outcome.succeeded()).isFalse();
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.TIMEOUT);
        assertThat(millis).isLessThan(1_500);
        assertThat(primary.get()).isEqualTo(1);
        assertThat(stores.settled).contains(AiErrorKind.TIMEOUT.name());
        assertThat(stores.used).isPositive();
    }

    @Test
    @DisplayName("모든 모델이 실패해도 예외가 밖으로 나가지 않는다")
    void allProvidersFailReturnsEmpty() {
        // given
        AiGateway gateway = gateway(
                client(AiProvider.ANTHROPIC, new AtomicInteger(), () -> {
                    throw new IllegalStateException("boom");
                }),
                client(AiProvider.OPENAI, new AtomicInteger(), () -> {
                    throw new IllegalStateException("boom");
                }));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isFalse();
        assertThat(outcome.resultOptional()).isEmpty();
    }

    @Test
    @DisplayName("연속 실패로 차단기가 열리면 그 모델을 건너뛰고 대체 모델로 바로 간다")
    void openCircuitSkipsFailedProvider() {
        // given
        properties.getResilience().setSameModelRetries(0);
        properties.getResilience().setMinimumNumberOfCalls(2);
        properties.getResilience().setSlidingWindowSize(2);
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, error(AiErrorKind.SERVER_ERROR, 500)),
                client(AiProvider.OPENAI, fallback, answer(AiProvider.OPENAI, "OK")));
        gateway.complete(AiPayloads.healthProbe());
        gateway.complete(AiPayloads.healthProbe());

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(gateway.circuitState(AiProvider.ANTHROPIC)).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(primary.get()).isEqualTo(2);
        assertThat(outcome.result().provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(stores.blocked).contains(AiBlockReason.CIRCUIT_OPEN.name());
    }

    @Test
    @DisplayName("차단기가 열린 뒤 대기 시간이 지나면 한 번 시험 호출해서 성공하면 다시 닫힌다")
    void circuitRecoversAfterWait() throws Exception {
        // given
        properties.getResilience().setSameModelRetries(0);
        properties.getResilience().setMinimumNumberOfCalls(2);
        properties.getResilience().setSlidingWindowSize(2);
        properties.getResilience().setCircuitOpenWait(Duration.ofMillis(200));
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, () -> {
            if (primary.get() <= 2) {
                throw new AiCallException(AiErrorKind.SERVER_ERROR, 500, "down");
            }
            return new AiResult(AiProvider.ANTHROPIC, "OK", 3, 1, 2, 1);
        }));
        gateway.complete(AiPayloads.healthProbe());
        gateway.complete(AiPayloads.healthProbe());
        Thread.sleep(300);

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isTrue();
        assertThat(gateway.circuitState(AiProvider.ANTHROPIC)).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("사용 스위치가 꺼져 있으면 모델을 호출하지 않는다")
    void killSwitchBlocksCalls() {
        // given
        stores.controlState = AiControlGate.State.DISABLED;
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.KILL_SWITCH);
        assertThat(primary.get()).isZero();
    }

    @Test
    @DisplayName("사용 스위치를 읽을 수 없으면 막는다")
    void unreadableControlBlocks() {
        // given
        stores.controlState = AiControlGate.State.UNAVAILABLE;
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.CONTROL_UNAVAILABLE);
        assertThat(primary.get()).isZero();
    }

    @Test
    @DisplayName("비용 한도를 넘으면 호출하지 않고 대체 모델로도 넘어가지 않는다")
    void budgetExceededStopsEverything() {
        // given
        stores.limit = new BigDecimal("0.0001");
        AtomicInteger primary = new AtomicInteger();
        AtomicInteger fallback = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")),
                client(AiProvider.OPENAI, fallback, answer(AiProvider.OPENAI, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.BUDGET_EXCEEDED);
        assertThat(primary.get()).isZero();
        assertThat(fallback.get()).isZero();
    }

    @Test
    @DisplayName("비용 장부를 쓸 수 없으면 호출하지 않는다")
    void unavailableLedgerBlocks() {
        // given
        stores.ledgerDown = true;
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.BUDGET_UNAVAILABLE);
        assertThat(primary.get()).isZero();
    }

    @Test
    @DisplayName("단가 설정이 없으면 비용을 계산할 수 없으므로 호출하지 않는다")
    void missingPriceBlocks() {
        // given
        properties.getAnthropic().setInputWonPerMillionTokens(null);
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.PRICE_NOT_CONFIGURED);
        assertThat(primary.get()).isZero();
    }

    @Test
    @DisplayName("동시 호출이 3건이면 네 번째는 기다리지 않고 막힌다")
    void fourthConcurrentCallIsRejected() throws Exception {
        // given
        CountDownLatch inside = new CountDownLatch(3);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, () -> {
            inside.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new AiResult(AiProvider.ANTHROPIC, "OK", 3, 1, 2, 1);
        }));
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Future<AiCallOutcome>> running = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            running.add(pool.submit(() -> gateway.complete(AiPayloads.healthProbe())));
        }
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        // when
        AiCallOutcome fourth = gateway.complete(AiPayloads.healthProbe());
        release.countDown();

        // then
        assertThat(fourth.reason()).isEqualTo(AiBlockReason.CONCURRENCY_LIMIT);
        for (Future<AiCallOutcome> future : running) {
            assertThat(future.get(5, TimeUnit.SECONDS).succeeded()).isTrue();
        }
        assertThat(primary.get()).isEqualTo(3);
        pool.shutdownNow();
    }

    @Test
    @DisplayName("분류 없는 문자열 호출은 모델에 닿지 않는다")
    void unclassifiedStringCallIsBlocked() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템",
                "홍길동 환자 와파린 처방");

        // then
        assertThat(result).isEmpty();
        assertThat(primary.get()).isZero();
        assertThat(stores.blocked).contains(AiBlockReason.UNCLASSIFIED.name());
    }

    @Test
    @DisplayName("이 패키지에서 직접 만든 요청은 허용된 생성 경로가 아니라서 막힌다")
    void requestFromUnregisteredOriginIsBlocked() {
        // given
        AtomicInteger primary = new AtomicInteger();
        AiGateway gateway = gateway(client(AiProvider.ANTHROPIC, primary, answer(AiProvider.ANTHROPIC, "OK")));
        AiRequest forged = AiRequest.of(AiTask.HEALTH_PROBE, AiSource.SYNTHETIC_HEALTH_PROBE,
                AiDataGrade.G0_SYNTHETIC, Map.of("probe", "ping"));

        // when
        AiCallOutcome outcome = gateway.complete(forged);

        // then
        assertThat(outcome.reason()).isEqualTo(AiBlockReason.ORIGIN_NOT_ALLOWED);
        assertThat(primary.get()).isZero();
    }

    @Test
    @DisplayName("제공사 예외 메시지에 입력이 섞여도 로그와 지표에는 입력이 남지 않는다")
    void logsAndMetricsDoNotContainPrompt() {
        // given
        Logger logger = (Logger) LoggerFactory.getLogger(AiGateway.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        AiGateway gateway = gateway(
                client(AiProvider.ANTHROPIC, new AtomicInteger(), () -> {
                    throw new IllegalStateException("echo: " + SYNTHETIC_TEXT);
                }),
                client(AiProvider.OPENAI, new AtomicInteger(), () -> {
                    throw new AiCallException(AiErrorKind.SERVER_ERROR, 500, "echo: " + SYNTHETIC_TEXT);
                }));

        try {
            // when
            gateway.complete(AiPayloads.syntheticEval("case-01"));
        } finally {
            logger.detachAppender(appender);
        }

        // then
        StringBuilder logs = new StringBuilder();
        for (ILoggingEvent event : appender.list) {
            logs.append(event.getFormattedMessage()).append('\n');
            if (event.getThrowableProxy() != null) {
                logs.append(event.getThrowableProxy().getMessage()).append('\n');
            }
        }
        assertThat(logs.toString()).contains("provider=ANTHROPIC", "provider=OPENAI", "kind=SERVER_ERROR");
        assertThat(logs.toString()).doesNotContain("김가명", "혈압");
        for (Meter meter : registry.getMeters()) {
            assertThat(meter.getId().toString()).doesNotContain("김가명", "혈압", "case-01");
        }
    }
}
