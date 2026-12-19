package com.sleekydz86.core.ai;

import java.math.BigDecimal;

public interface AiBudgetLedger {

    Reservation reserve(String requestId, AiTask task, AiSource source, AiProvider provider, BigDecimal estimatedWon);

    void settle(long callId, BigDecimal actualWon, int inputTokens, int outputTokens, long latencyMillis, String outcome);

    void release(long callId, String outcome);

    void recordBlocked(String requestId, AiTask task, AiSource source, AiProvider provider, AiBlockReason reason);

    record Reservation(Long callId, AiBlockReason blockReason) {

        public static Reservation granted(long callId) {
            return new Reservation(callId, null);
        }

        public static Reservation blocked(AiBlockReason reason) {
            return new Reservation(null, reason);
        }

        public boolean granted() {
            return callId != null;
        }
    }
}
