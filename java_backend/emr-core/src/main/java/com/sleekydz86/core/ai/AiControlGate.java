package com.sleekydz86.core.ai;

public interface AiControlGate {

    State check(AiTask task, AiProvider provider);

    enum State {
        ENABLED,
        DISABLED,
        UNAVAILABLE
    }
}
