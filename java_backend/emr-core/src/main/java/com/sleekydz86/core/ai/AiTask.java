package com.sleekydz86.core.ai;

public enum AiTask {
    PRESCRIPTION_EXPLANATION("prescription-explanation");

    private final String key;

    AiTask(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
