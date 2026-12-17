package com.sleekydz86.core.security.keycheck;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

@Component
public class KeyIntegrityGuard {

    private final AtomicReference<KeyIntegrityState> state = new AtomicReference<>(KeyIntegrityState.UNVERIFIED);

    public KeyIntegrityState state() {
        return state.get();
    }

    void update(KeyIntegrityState next) {
        state.set(next);
    }

    public void requireEncryption() {
        KeyIntegrityState current = state.get();
        if (current.isEncryptionBlocked()) {
            throw new KeyIntegrityException(current);
        }
    }

    public void requireHmac() {
        KeyIntegrityState current = state.get();
        if (current.isHmacBlocked()) {
            throw new KeyIntegrityException(current);
        }
    }
}
