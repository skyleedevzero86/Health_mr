package com.sleekydz86.core.ai;

public enum AiErrorKind {
    TIMEOUT(false, true),
    RATE_LIMITED(true, false),
    SPEND_LIMIT(false, false),
    SERVER_ERROR(true, false),
    CLIENT_ERROR(false, false),
    IO_ERROR(true, true),
    EMPTY_RESPONSE(false, false),
    UNKNOWN(false, true);

    private final boolean retryableOnSameModel;
    private final boolean possiblyBilled;

    AiErrorKind(boolean retryableOnSameModel, boolean possiblyBilled) {
        this.retryableOnSameModel = retryableOnSameModel;
        this.possiblyBilled = possiblyBilled;
    }

    public boolean retryableOnSameModel() {
        return retryableOnSameModel;
    }

    public boolean possiblyBilled() {
        return possiblyBilled;
    }
}
