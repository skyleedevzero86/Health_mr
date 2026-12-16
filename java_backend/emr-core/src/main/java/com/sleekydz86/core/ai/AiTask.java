package com.sleekydz86.core.ai;

public enum AiTask {
    PRESCRIPTION_EXPLANATION("prescription-explanation", ""),
    HEALTH_PROBE("health-probe", "Reply with the single word OK."),
    SYNTHETIC_EVAL("synthetic-eval", "You are evaluated on synthetic test data. Answer briefly."),
    OPS_DAILY_SUMMARY("ops-daily-summary", "Summarize these AI operation metrics for an operator in two short sentences.");

    private final String key;
    private final String systemPrompt;

    AiTask(String key, String systemPrompt) {
        this.key = key;
        this.systemPrompt = systemPrompt;
    }

    public String key() {
        return key;
    }

    public String systemPrompt() {
        return systemPrompt;
    }
}
