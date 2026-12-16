package com.sleekydz86.core.ai;

import java.util.Optional;

public record AiCallOutcome(String requestId, AiResult result, AiBlockReason reason) {

    public static AiCallOutcome success(String requestId, AiResult result) {
        return new AiCallOutcome(requestId, result, null);
    }

    public static AiCallOutcome failed(String requestId, AiBlockReason reason) {
        return new AiCallOutcome(requestId, null, reason);
    }

    public boolean succeeded() {
        return result != null;
    }

    public Optional<AiResult> resultOptional() {
        return Optional.ofNullable(result);
    }
}
