package com.sleekydz86.emrclinical.prescription.api;

import com.sleekydz86.emrclinical.prescription.api.exception.DrugApiUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.netty.channel.ChannelException;
import io.netty.channel.ConnectTimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriBuilder;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Slf4j
public final class PublicDrugApi {

    private static final String SUCCESS = "00";
    private static final String NO_DATA = "03";
    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final Duration NO_RETRY_AFTER_FAILURE = Duration.ofSeconds(30);
    private static final ThreadLocal<Budget> BUDGET = new ThreadLocal<>();

    private record Budget(long endsAt, Duration share) {
        Duration left() {
            return Duration.ofNanos(Math.max(0, endsAt - System.nanoTime()));
        }
    }

    private final String name;
    private final CircuitBreaker silence;
    private volatile long failedAt;
    private volatile boolean failed;

    PublicDrugApi(String name) {
        this.name = name;
        this.silence = CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowSize(2)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(100)
                .recordException(PublicDrugApi::silent)
                .permittedNumberOfCallsInHalfOpenState(1)
                .waitDurationInOpenState(NO_RETRY_AFTER_FAILURE)
                .build());
    }

    public static <T> T within(Duration limit, Supplier<T> lookups) {
        if (BUDGET.get() != null) {
            return lookups.get();
        }
        BUDGET.set(new Budget(System.nanoTime() + limit.toNanos(), limit.dividedBy(2)));
        try {
            return lookups.get();
        } finally {
            BUDGET.remove();
        }
    }

    static URI address(UriBuilder builder, String path, String key, Map<String, Object> conditions) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("serviceKey", key.contains("%") ? URLDecoder.decode(key, StandardCharsets.UTF_8) : key);
        conditions.forEach((name, value) -> {
            if (value != null && !value.toString().isBlank()) {
                values.put(name, value);
            }
        });
        builder.path(path);
        values.keySet().forEach(name -> builder.queryParam(name, "{" + name + "}"));
        return builder.build(values);
    }

    <T> Mono<T> call(Mono<T> request, int retries, long delayMillis) {
        return Mono.defer(() -> {
            Budget budget = BUDGET.get();
            if (budget != null && budget.left().isZero()) {
                log.warn("{} 에 묻지 않았습니다. 처방 한 건에 쓸 조회 시간이 끝났습니다.", name);
                return Mono.error(new DrugApiUnavailableException());
            }
            return ask(request, budget).retryWhen(Retry.fixedDelay(failedJustNow() ? 0 : retries, Duration.ofMillis(delayMillis))
                            .filter(error -> serverError(error) && (budget == null || budget.left().toMillis() > delayMillis)))
                    .doOnSuccess(answer -> failed = false)
                    .onErrorMap(this::unavailable);
        });
    }

    private <T> Mono<T> ask(Mono<T> request, Budget budget) {
        return Mono.defer(() -> {
            Duration full = budget != null && budget.share().compareTo(LIMIT) < 0 ? budget.share() : LIMIT;
            Duration wait = budget != null && budget.left().compareTo(full) < 0 ? budget.left() : full;
            if (!silence.tryAcquirePermission()) {
                return Mono.error(CallNotPermittedException.createCallNotPermittedException(silence));
            }
            long started = System.nanoTime();
            return request.timeout(wait)
                    .doOnSuccess(answer -> silence.onSuccess(System.nanoTime() - started, TimeUnit.NANOSECONDS))
                    .doOnError(error -> {
                        if (silent(error) && wait.toNanos() < full.toNanos() / 10 * 9) {
                            silence.releasePermission();
                        } else {
                            silence.onError(System.nanoTime() - started, TimeUnit.NANOSECONDS, error);
                        }
                    })
                    .doOnCancel(silence::releasePermission);
        });
    }

    private static boolean silent(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TimeoutException || cause instanceof ChannelException
                    || cause instanceof ConnectTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private boolean failedJustNow() {
        return failed && System.nanoTime() - failedAt < NO_RETRY_AFTER_FAILURE.toNanos();
    }

    private DrugApiUnavailableException unavailable(Throwable error) {
        Throwable cause = Exceptions.isRetryExhausted(error) && error.getCause() != null ? error.getCause() : error;
        failedAt = System.nanoTime();
        failed = true;
        log.error("{} 호출이 실패했습니다. 까닭={} 응답 상태={}", name, cause.getClass().getSimpleName(),
                cause instanceof WebClientResponseException answered ? answered.getStatusCode().value() : "없음");
        return new DrugApiUnavailableException();
    }

    public static boolean found(String name, String resultCode) {
        if (SUCCESS.equals(resultCode)) {
            return true;
        }
        if (NO_DATA.equals(resultCode)) {
            return false;
        }
        log.error("{} 가 결과 대신 오류를 답했습니다. 결과 코드={}", name,
                resultCode != null && resultCode.matches("\\w{1,10}") ? resultCode : "알 수 없음");
        throw new DrugApiUnavailableException();
    }

    private static boolean serverError(Throwable error) {
        return error instanceof WebClientResponseException answered && answered.getStatusCode().is5xxServerError();
    }
}
