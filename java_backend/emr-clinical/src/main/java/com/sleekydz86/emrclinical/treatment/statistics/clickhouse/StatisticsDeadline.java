package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@Slf4j
public final class StatisticsDeadline {

    private static final ThreadLocal<StatisticsDeadline> CURRENT = new ThreadLocal<>();

    private final Duration limit;
    private final long startedNanos = System.nanoTime();
    private final long startedMillis = System.currentTimeMillis();
    private final AtomicInteger working = new AtomicInteger(1);
    private volatile StatisticsUse use;
    private volatile Runnable whenDone = () -> {
    };

    private StatisticsDeadline(Duration limit) {
        this.limit = limit;
    }

    public static void start(Duration limit) {
        CURRENT.set(new StatisticsDeadline(limit));
    }

    public static void clear() {
        StatisticsDeadline deadline = CURRENT.get();
        CURRENT.remove();
        if (deadline != null) {
            deadline.leave();
        }
    }

    static StatisticsDeadline current() {
        return CURRENT.get();
    }

    public static void check() {
        StatisticsDeadline deadline = CURRENT.get();
        if (deadline != null) {
            deadline.remaining();
        }
    }

    public static <T> T within(Supplier<T> work) {
        StatisticsDeadline deadline = CURRENT.get();
        return deadline == null ? work.get() : deadline.run(work, () -> {
        });
    }

    StatisticsUse use() {
        return use;
    }

    void use(StatisticsUse registered) {
        use = registered;
    }

    void whenDone(Runnable action) {
        whenDone = action;
    }

    private void leave() {
        if (working.decrementAndGet() == 0) {
            whenDone.run();
        }
    }

    boolean expired() {
        return !limit.minus(elapsed()).isPositive();
    }

    Duration remaining() {
        Duration left = limit.minus(elapsed());
        if (!left.isPositive()) {
            throw exceeded(null);
        }
        return left;
    }

    <T> T run(Supplier<T> work, Runnable stop) {
        Duration left = remaining();
        FutureTask<T> task = new FutureTask<>(work::get);
        working.incrementAndGet();
        Thread.ofPlatform().daemon().name("statistics-request").start(() -> {
            task.run();
            leave();
            if (task.isCancelled()) {
                log.warn("응답을 먼저 끝낸 통계 작업이 뒤늦게 끝났습니다. 요청이 들어온 때 {} 그 뒤 {}ms", startedMillis, elapsed().toMillis());
            }
        });
        try {
            T result = task.get(left.toNanos(), TimeUnit.NANOSECONDS);
            remaining();
            return result;
        } catch (TimeoutException e) {
            task.cancel(false);
            stop.run();
            throw exceeded(e);
        } catch (InterruptedException e) {
            task.cancel(false);
            stop.run();
            Thread.currentThread().interrupt();
            throw new BaseException(ErrorCode.STATISTICS_UNAVAILABLE, ErrorCode.STATISTICS_UNAVAILABLE.getMessage(), e);
        } catch (ExecutionException e) {
            if (!limit.minus(elapsed()).isPositive()) {
                throw exceeded(e.getCause());
            }
            if (e.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            if (e.getCause() instanceof Error failure) {
                throw failure;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private Duration elapsed() {
        Duration steady = Duration.ofNanos(System.nanoTime() - startedNanos);
        Duration wall = Duration.ofMillis(System.currentTimeMillis() - startedMillis);
        return steady.compareTo(wall) > 0 ? steady : wall;
    }

    private BaseException exceeded(Throwable cause) {
        return new BaseException(ErrorCode.STATISTICS_UNAVAILABLE,
                "통계 조회가 제한 시간 " + limit.toSeconds() + "초를 넘겨 중단했습니다. 잠시 뒤 다시 조회해 주세요.", cause);
    }
}
