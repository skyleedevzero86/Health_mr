package com.sleekydz86.core.ai;

public record AiResult(AiProvider provider, String text, int totalTokens, long millis) {
}
