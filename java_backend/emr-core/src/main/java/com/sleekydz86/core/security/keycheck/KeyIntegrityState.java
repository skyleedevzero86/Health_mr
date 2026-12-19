package com.sleekydz86.core.security.keycheck;

public enum KeyIntegrityState {
    UNVERIFIED(true, true),
    VERIFIED(false, false),
    ENCRYPTION_KEY_MISMATCH(true, false),
    HMAC_KEY_MISMATCH(false, true),
    BOTH_KEYS_MISMATCH(true, true),
    CHECK_ROW_MISSING(true, true);

    private final boolean encryptionBlocked;
    private final boolean hmacBlocked;

    KeyIntegrityState(boolean encryptionBlocked, boolean hmacBlocked) {
        this.encryptionBlocked = encryptionBlocked;
        this.hmacBlocked = hmacBlocked;
    }

    public boolean isEncryptionBlocked() {
        return encryptionBlocked;
    }

    public boolean isHmacBlocked() {
        return hmacBlocked;
    }
}
