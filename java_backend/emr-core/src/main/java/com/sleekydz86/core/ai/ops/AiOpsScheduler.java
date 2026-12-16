package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.ai.AiBlockReason;
import com.sleekydz86.core.ai.AiCallOutcome;
import com.sleekydz86.core.ai.AiControlGate;
import com.sleekydz86.core.ai.AiGateway;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiTask;
import com.sleekydz86.core.ai.job.AiJobRunner;
import com.sleekydz86.core.ai.store.JdbcAiBudgetLedger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
public class AiOpsScheduler {

    public static final String HEALTH_JOB_NAME = "AI_HEALTH_PROBE";

    private final AiGateway gateway;
    private final AiControlGate controlGate;
    private final JdbcAiBudgetLedger ledger;
    private final Clock clock;
    private final AiJobRunner jobRunner;
    private final Duration interval;
    private static final Set<AiBlockReason> LOCAL_BLOCKS = Set.of(AiBlockReason.BUDGET_EXCEEDED,
            AiBlockReason.BUDGET_UNAVAILABLE, AiBlockReason.RATE_LIMITED, AiBlockReason.CONCURRENCY_LIMIT,
            AiBlockReason.KILL_SWITCH, AiBlockReason.CONTROL_UNAVAILABLE, AiBlockReason.PRICE_NOT_CONFIGURED);

    private final Map<AiProvider, ProbeStatus> lastProbe = new EnumMap<>(AiProvider.class);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ai-health-check");
        thread.setDaemon(true);
        return thread;
    });

    public AiOpsScheduler(AiGateway gateway, AiControlGate controlGate, JdbcAiBudgetLedger ledger, Clock clock,
            AiJobRunner jobRunner, Duration interval) {
        this.gateway = gateway;
        this.controlGate = controlGate;
        this.ledger = ledger;
        this.clock = clock;
        this.jobRunner = jobRunner;
        this.interval = interval;
    }

    @Scheduled(fixedDelayString = "${sleekydz86.ai.health.interval:PT5M}",
            initialDelayString = "${sleekydz86.ai.health.interval:PT5M}")
    public void scheduledHealthCheck() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    runHealthCheck();
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException e) {
            running.set(false);
            log.error("AI 상태 확인을 시작하지 못했습니다 예외={} 결과=업무에는 영향 없음", e.getClass().getName());
        }
    }

    @jakarta.annotation.PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public void runHealthCheck() {
        try {
            ledger.reclaimStaleReservations();
            long slotSeconds = Math.max(60, interval.toSeconds());
            String window = Long.toString(clock.instant().getEpochSecond() / slotSeconds);
            jobRunner.run(HEALTH_JOB_NAME, window, claim -> {
                for (AiProvider provider : AiProvider.values()) {
                    probe(provider);
                }
                return AiProvider.values().length;
            });
        } catch (RuntimeException e) {
            log.error("AI 상태 확인이 실패했습니다 예외={} 결과=업무에는 영향 없음", e.getClass().getName());
        }
    }

    public synchronized Map<AiProvider, ProbeStatus> lastProbe() {
        return new EnumMap<>(lastProbe);
    }

    private void probe(AiProvider provider) {
        if (!gateway.isConfigured(provider)) {
            store(provider, "NOT_CONFIGURED", null);
            return;
        }
        if (controlGate.check(AiTask.HEALTH_PROBE, provider) != AiControlGate.State.ENABLED) {
            store(provider, "SKIPPED_DISABLED", null);
            return;
        }
        AiCallOutcome outcome = gateway.completeOn(provider, AiPayloads.healthProbe());
        String status = outcome.succeeded() ? "UP"
                : LOCAL_BLOCKS.contains(outcome.reason()) ? "BLOCKED" : "DOWN";
        store(provider, status, outcome.reason() == null ? null : outcome.reason().name());
    }

    private synchronized void store(AiProvider provider, String status, String reason) {
        lastProbe.put(provider, new ProbeStatus(status, reason, clock.instant()));
    }

    public record ProbeStatus(String status, String reason, Instant checkedAt) {
    }
}
