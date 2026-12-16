package com.sleekydz86.core.ai;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

class InMemoryAiStores implements AiControlGate, AiBudgetLedger {

    AiControlGate.State controlState = AiControlGate.State.ENABLED;
    BigDecimal limit = new BigDecimal("1000");
    BigDecimal used = BigDecimal.ZERO;
    BigDecimal reserved = BigDecimal.ZERO;
    boolean ledgerDown = false;
    final List<String> blocked = Collections.synchronizedList(new ArrayList<>());
    final List<String> settled = Collections.synchronizedList(new ArrayList<>());
    private final Map<Long, BigDecimal> reservations = new HashMap<>();
    private final AtomicLong ids = new AtomicLong();

    @Override
    public State check(AiTask task, AiProvider provider) {
        return controlState;
    }

    @Override
    public synchronized Reservation reserve(String requestId, AiTask task, AiSource source, AiProvider provider,
            BigDecimal estimatedWon) {
        if (ledgerDown) {
            blocked.add(AiBlockReason.BUDGET_UNAVAILABLE.name());
            return Reservation.blocked(AiBlockReason.BUDGET_UNAVAILABLE);
        }
        if (used.add(reserved).add(estimatedWon).compareTo(limit) > 0) {
            blocked.add(AiBlockReason.BUDGET_EXCEEDED.name());
            return Reservation.blocked(AiBlockReason.BUDGET_EXCEEDED);
        }
        long id = ids.incrementAndGet();
        reserved = reserved.add(estimatedWon);
        reservations.put(id, estimatedWon);
        return Reservation.granted(id);
    }

    @Override
    public synchronized void settle(long callId, BigDecimal actualWon, int inputTokens, int outputTokens,
            long latencyMillis, String outcome) {
        BigDecimal estimate = reservations.remove(callId);
        if (estimate == null) {
            return;
        }
        reserved = reserved.subtract(estimate);
        used = used.add(actualWon);
        settled.add(outcome);
    }

    @Override
    public synchronized void release(long callId, String outcome) {
        settle(callId, BigDecimal.ZERO, 0, 0, 0, outcome);
    }

    @Override
    public void recordBlocked(String requestId, AiTask task, AiSource source, AiProvider provider,
            AiBlockReason reason) {
        blocked.add(reason.name());
    }
}
