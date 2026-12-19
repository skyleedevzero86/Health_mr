package com.sleekydz86.core.ai;

public record AiResult(AiProvider provider, String text, int totalTokens, long millis, int inputTokens,
        int outputTokens) {

    public AiResult(AiProvider provider, String text, int totalTokens, long millis) {
        this(provider, text, totalTokens, millis, 0, 0);
    }
}
