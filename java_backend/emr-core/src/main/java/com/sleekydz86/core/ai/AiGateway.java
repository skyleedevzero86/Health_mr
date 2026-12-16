package com.sleekydz86.core.ai;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
public class AiGateway {

    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private static final int PROMPT_TOKEN_MARGIN = 50;

    private final Map<AiProvider, AiTextClient> clients;
    private final AiProperties properties;
    private final AiDataPolicy policy;
    private final AiControlGate controlGate;
    private final AiBudgetLedger ledger;
    private final AiMetrics metrics;
    private final Clock clock;
    private final Map<AiProvider, CircuitBreaker> breakers = new EnumMap<>(AiProvider.class);
    private final Map<AiProvider, Instant> spendBlockedUntil = new ConcurrentHashMap<>();
    private final RateLimiter rateLimiter;
    private final Semaphore concurrency;
    private final ThreadPoolExecutor executor;

    public AiGateway(Map<AiProvider, AiTextClient> clients, AiProperties properties, AiDataPolicy policy,
            AiControlGate controlGate, AiBudgetLedger ledger, AiMetrics metrics, Clock clock) {
        this.clients = clients;
        this.properties = properties;
        this.policy = policy;
        this.controlGate = controlGate;
        this.ledger = ledger;
        this.metrics = metrics;
        this.clock = clock;
        AiProperties.Resilience resilience = properties.getResilience();
        CircuitBreakerConfig breakerConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(resilience.getFailureRateThreshold())
                .slidingWindowSize(resilience.getSlidingWindowSize())
                .minimumNumberOfCalls(resilience.getMinimumNumberOfCalls())
                .waitDurationInOpenState(resilience.getCircuitOpenWait())
                .permittedNumberOfCallsInHalfOpenState(1)
                .build();
        for (AiProvider provider : AiProvider.values()) {
            CircuitBreaker breaker = CircuitBreaker.of("ai-" + provider.name().toLowerCase(), breakerConfig);
            breakers.put(provider, breaker);
            metrics.circuitGauge(provider, () -> stateCode(breaker.getState()));
        }
        this.rateLimiter = RateLimiter.of("ai-calls", RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, resilience.getCallsPerMinute()))
                .limitRefreshPeriod(Duration.ofMinutes(1))
                .timeoutDuration(Duration.ZERO)
                .build());
        int maxConcurrent = Math.max(1, resilience.getMaxConcurrentCalls());
        this.concurrency = new Semaphore(maxConcurrent);
        AtomicInteger threadNumber = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(maxConcurrent, maxConcurrent * 2, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "ai-call-" + threadNumber.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    public Optional<AiResult> complete(AiTask task, String systemPrompt, String userPrompt) {
        return complete(task, systemPrompt, userPrompt, List.of());
    }

    public Optional<AiResult> complete(AiTask task, String systemPrompt, String userPrompt,
            Collection<String> knownTerms) {
        return complete(AiRequest.unclassified(task, userPrompt)).resultOptional();
    }

    public AiCallOutcome complete(AiRequest request) {
        return execute(request, properties.order(request.task()));
    }

    public AiCallOutcome completeOn(AiProvider provider, AiRequest request) {
        return execute(request, List.of(provider));
    }

    public CircuitBreaker.State circuitState(AiProvider provider) {
        return breakers.get(provider).getState();
    }

    public Optional<Instant> spendBlockedUntil(AiProvider provider) {
        return Optional.ofNullable(spendBlockedUntil.get(provider));
    }

    public boolean isConfigured(AiProvider provider) {
        return clients.containsKey(provider);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    private AiCallOutcome execute(AiRequest request, List<AiProvider> order) {
        String requestId = UUID.randomUUID().toString();
        AiTask task = request.task();
        Optional<AiBlockReason> policyBlock = policy.check(request);
        if (policyBlock.isPresent()) {
            return blocked(requestId, request, null, policyBlock.get());
        }
        if (!concurrency.tryAcquire()) {
            return blocked(requestId, request, null, AiBlockReason.CONCURRENCY_LIMIT);
        }
        try {
            String systemPrompt = task.systemPrompt();
            String userPrompt = request.render();
            long deadline = System.nanoTime() + properties.getTimeout().toNanos();
            AiBlockReason lastReason = AiBlockReason.NO_PROVIDER;
            for (AiProvider provider : order) {
                AiTextClient client = clients.get(provider);
                if (client == null) {
                    continue;
                }
                AiControlGate.State control = controlGate.check(task, provider);
                if (control != AiControlGate.State.ENABLED) {
                    lastReason = control == AiControlGate.State.DISABLED
                            ? AiBlockReason.KILL_SWITCH : AiBlockReason.CONTROL_UNAVAILABLE;
                    ledger.recordBlocked(requestId, task, request.source(), provider, lastReason);
                    continue;
                }
                if (isSpendBlocked(provider)) {
                    lastReason = AiBlockReason.SPEND_LIMIT;
                    ledger.recordBlocked(requestId, task, request.source(), provider, lastReason);
                    continue;
                }
                AiProperties.Credential credential = properties.credential(provider);
                if (!credential.isPriced()) {
                    lastReason = AiBlockReason.PRICE_NOT_CONFIGURED;
                    ledger.recordBlocked(requestId, task, request.source(), provider, lastReason);
                    continue;
                }
                ProviderResult providerResult = callProvider(requestId, request, provider, client, credential,
                        systemPrompt, userPrompt, deadline);
                if (providerResult.result != null) {
                    metrics.request(task, "SUCCESS", null);
                    return AiCallOutcome.success(requestId, providerResult.result);
                }
                lastReason = providerResult.reason;
                if (providerResult.stopAll) {
                    break;
                }
            }
            metrics.request(task, "FAILED", lastReason);
            log.warn("AI 호출을 마치지 못했습니다 requestId={} task={} reason={} 결과=AI 없이 업무 진행",
                    requestId, task, lastReason);
            return AiCallOutcome.failed(requestId, lastReason);
        } finally {
            concurrency.release();
        }
    }

    private ProviderResult callProvider(String requestId, AiRequest request, AiProvider provider,
            AiTextClient client, AiProperties.Credential credential, String systemPrompt, String userPrompt,
            long deadline) {
        AiTask task = request.task();
        CircuitBreaker breaker = breakers.get(provider);
        AiProperties.Resilience resilience = properties.getResilience();
        int attemptsLeft = 1 + Math.max(0, resilience.getSameModelRetries());
        AiBlockReason reason = AiBlockReason.ALL_PROVIDERS_FAILED;
        while (attemptsLeft-- > 0) {
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos < resilience.getMinimumAttemptTime().toNanos()) {
                return ProviderResult.stop(AiBlockReason.TIMEOUT);
            }
            if (!breaker.tryAcquirePermission()) {
                ledger.recordBlocked(requestId, task, request.source(), provider, AiBlockReason.CIRCUIT_OPEN);
                return ProviderResult.next(AiBlockReason.CIRCUIT_OPEN);
            }
            if (!rateLimiter.acquirePermission()) {
                breaker.releasePermission();
                ledger.recordBlocked(requestId, task, request.source(), provider, AiBlockReason.RATE_LIMITED);
                return ProviderResult.stop(AiBlockReason.RATE_LIMITED);
            }
            BigDecimal estimate = estimate(credential, systemPrompt, userPrompt);
            AiBudgetLedger.Reservation reservation = ledger.reserve(requestId, task, request.source(), provider,
                    estimate);
            if (!reservation.granted()) {
                breaker.releasePermission();
                return ProviderResult.stop(reservation.blockReason());
            }
            long started = System.nanoTime();
            AiResult result;
            try {
                result = callWithTimeout(client, systemPrompt, userPrompt, deadline - System.nanoTime());
            } catch (RejectedExecutionException e) {
                breaker.releasePermission();
                ledger.release(reservation.callId(), AiBlockReason.CONCURRENCY_LIMIT.name());
                return ProviderResult.stop(AiBlockReason.CONCURRENCY_LIMIT);
            } catch (Throwable e) {
                long millis = elapsedMillis(started);
                AiErrorClassifier.Classified classified = AiErrorClassifier.classify(e);
                breaker.onError(millis, TimeUnit.MILLISECONDS, e);
                BigDecimal charged = classified.kind().possiblyBilled() ? estimate : BigDecimal.ZERO;
                ledger.settle(reservation.callId(), charged, 0, 0, millis, classified.kind().name());
                metrics.attempt(provider, classified.kind().name(), millis);
                log.error("AI 호출 실패 requestId={} task={} provider={} kind={} status={} 예외={} 원인={} "
                                + "조치=외부 모델 상태와 API 키와 네트워크 확인",
                        requestId, task, provider, classified.kind(), classified.statusCode(),
                        e.getClass().getName(), rootCauseName(e));
                if (classified.kind() == AiErrorKind.SPEND_LIMIT) {
                    blockUntilNextMonth(provider);
                    return ProviderResult.next(AiBlockReason.SPEND_LIMIT);
                }
                reason = classified.kind() == AiErrorKind.TIMEOUT ? AiBlockReason.TIMEOUT
                        : AiBlockReason.ALL_PROVIDERS_FAILED;
                if (!classified.kind().retryableOnSameModel() || attemptsLeft == 0) {
                    return ProviderResult.next(reason);
                }
                if (!sleepBackoff(resilience.getRetryBackoff(), deadline)) {
                    return ProviderResult.stop(AiBlockReason.TIMEOUT);
                }
                continue;
            }
            long millis = elapsedMillis(started);
            BigDecimal actual = actualCost(credential, result, estimate);
            if (actual.compareTo(estimate) > 0) {
                log.warn("AI 실제 비용이 예상 비용보다 큽니다 requestId={} provider={} 예상={} 실제={} 결과=한도를 조금 넘을 수 있음",
                        requestId, provider, estimate, actual);
            }
            if (result == null || result.text() == null || result.text().isBlank()) {
                breaker.onError(millis, TimeUnit.MILLISECONDS, new AiCallException(AiErrorKind.EMPTY_RESPONSE, 0,
                        "empty"));
                ledger.settle(reservation.callId(), actual, inputTokens(result), outputTokens(result), millis,
                        AiErrorKind.EMPTY_RESPONSE.name());
                metrics.attempt(provider, AiErrorKind.EMPTY_RESPONSE.name(), millis);
                log.warn("AI 응답이 비어 있어 다음 모델로 넘어갑니다 requestId={} task={} provider={} millis={}",
                        requestId, task, provider, millis);
                return ProviderResult.next(AiBlockReason.ALL_PROVIDERS_FAILED);
            }
            breaker.onSuccess(millis, TimeUnit.MILLISECONDS);
            ledger.settle(reservation.callId(), actual, result.inputTokens(), result.outputTokens(), millis,
                    "SUCCESS");
            metrics.attempt(provider, "SUCCESS", millis);
            metrics.tokens(provider, result.inputTokens(), result.outputTokens());
            metrics.cost(provider, actual);
            log.info("AI 호출 성공 requestId={} task={} provider={} tokens={} millis={}", requestId, task,
                    provider, result.totalTokens(), millis);
            return ProviderResult.success(result);
        }
        return ProviderResult.next(reason);
    }

    private AiResult callWithTimeout(AiTextClient client, String systemPrompt, String userPrompt,
            long remainingNanos) throws Throwable {
        Future<AiResult> future = executor.submit(() -> client.complete(systemPrompt, userPrompt));
        try {
            return future.get(Math.max(1, remainingNanos), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            throw e.getCause() == null ? e : e.getCause();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new TimeoutException("interrupted");
        }
    }

    private AiCallOutcome blocked(String requestId, AiRequest request, AiProvider provider, AiBlockReason reason) {
        ledger.recordBlocked(requestId, request.task(), request.source(), provider, reason);
        metrics.request(request.task(), "BLOCKED", reason);
        log.warn("AI 호출을 막았습니다 requestId={} task={} source={} reason={}", requestId, request.task(),
                request.source(), reason);
        return AiCallOutcome.failed(requestId, reason);
    }

    private boolean isSpendBlocked(AiProvider provider) {
        Instant until = spendBlockedUntil.get(provider);
        if (until == null) {
            return false;
        }
        if (clock.instant().isBefore(until)) {
            return true;
        }
        spendBlockedUntil.remove(provider, until);
        return false;
    }

    private void blockUntilNextMonth(AiProvider provider) {
        ZonedDateTime now = clock.instant().atZone(ZoneOffset.UTC);
        Instant until = now.withDayOfMonth(1).toLocalDate().plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        spendBlockedUntil.put(provider, until);
        log.error("AI 제공사 월 사용 한도에 도달했습니다 provider={} 차단해제={} 조치=제공사 콘솔에서 한도 확인", provider, until);
    }

    private boolean sleepBackoff(Duration backoff, long deadline) {
        long backoffNanos = backoff.toNanos();
        if (deadline - System.nanoTime() <= backoffNanos + properties.getResilience().getMinimumAttemptTime().toNanos()) {
            return false;
        }
        try {
            TimeUnit.NANOSECONDS.sleep(backoffNanos);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private BigDecimal estimate(AiProperties.Credential credential, String systemPrompt, String userPrompt) {
        long inputTokens = weightedLength(systemPrompt) + weightedLength(userPrompt) + PROMPT_TOKEN_MARGIN;
        return cost(credential, inputTokens, properties.getMaxTokens());
    }

    static long weightedLength(String text) {
        long weight = 0;
        for (int i = 0; i < text.length(); i++) {
            weight += text.charAt(i) < 128 ? 1 : 3;
        }
        return weight;
    }

    private BigDecimal actualCost(AiProperties.Credential credential, AiResult result, BigDecimal estimate) {
        if (result == null || (result.inputTokens() <= 0 && result.outputTokens() <= 0)) {
            return estimate;
        }
        return cost(credential, result.inputTokens(), result.outputTokens());
    }

    private static BigDecimal cost(AiProperties.Credential credential, long inputTokens, long outputTokens) {
        BigDecimal input = credential.getInputWonPerMillionTokens().multiply(BigDecimal.valueOf(inputTokens));
        BigDecimal output = credential.getOutputWonPerMillionTokens().multiply(BigDecimal.valueOf(outputTokens));
        return input.add(output).divide(MILLION, 4, RoundingMode.UP);
    }

    private static int inputTokens(AiResult result) {
        return result == null ? 0 : result.inputTokens();
    }

    private static int outputTokens(AiResult result) {
        return result == null ? 0 : result.outputTokens();
    }

    private static int stateCode(CircuitBreaker.State state) {
        return switch (state) {
            case CLOSED -> 0;
            case HALF_OPEN -> 1;
            case OPEN -> 2;
            default -> 3;
        };
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private static String rootCauseName(Throwable e) {
        Throwable root = e;
        int depth = 0;
        while (root.getCause() != null && root.getCause() != root && depth++ < 10) {
            root = root.getCause();
        }
        return root.getClass().getName();
    }

    private record ProviderResult(AiResult result, AiBlockReason reason, boolean stopAll) {

        static ProviderResult success(AiResult result) {
            return new ProviderResult(result, null, false);
        }

        static ProviderResult next(AiBlockReason reason) {
            return new ProviderResult(null, reason, false);
        }

        static ProviderResult stop(AiBlockReason reason) {
            return new ProviderResult(null, reason, true);
        }
    }
}
