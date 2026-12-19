package com.sleekydz86.core.ai;

public enum AiDataGrade {
    G0_SYNTHETIC(true),
    G1_OPERATIONAL(true),
    G2_PSEUDONYMIZED(false),
    G3_IDENTIFIABLE(false),
    UNCLASSIFIED(false);

    private final boolean externallyAllowed;

    AiDataGrade(boolean externallyAllowed) {
        this.externallyAllowed = externallyAllowed;
    }

    public boolean externallyAllowed() {
        return externallyAllowed;
    }
}
