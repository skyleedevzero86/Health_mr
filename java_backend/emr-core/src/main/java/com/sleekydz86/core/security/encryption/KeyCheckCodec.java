package com.sleekydz86.core.security.encryption;

import org.springframework.stereotype.Component;

@Component
public class KeyCheckCodec {

    public static final String LABEL = "health-mr-key-check-v1";

    public enum RrnMatch {
        DECRYPT_FAILED,
        NO_HASH,
        MATCH,
        MISMATCH
    }

    private final EncryptionService encryptionService;
    private final BlindIndexService blindIndexService;

    public KeyCheckCodec(EncryptionService encryptionService, BlindIndexService blindIndexService) {
        this.encryptionService = encryptionService;
        this.blindIndexService = blindIndexService;
    }

    public String encryptedLabel() {
        return encryptionService.encryptUnchecked(LABEL);
    }

    public String labelHmac() {
        return blindIndexService.hmacUnchecked(LABEL);
    }

    public boolean labelDecrypts(String encryptedLabel) {
        return encryptedLabel != null && LABEL.equals(encryptionService.decryptQuietly(encryptedLabel));
    }

    public boolean labelHmacMatches(String storedHmac) {
        return storedHmac != null && labelHmac().equals(storedHmac);
    }

    public boolean decrypts(String ciphertext) {
        return ciphertext != null && encryptionService.decryptQuietly(ciphertext) != null;
    }

    public RrnMatch checkRrn(String ciphertext, String storedHmac) {
        String plain = ciphertext == null ? null : encryptionService.decryptQuietly(ciphertext);
        if (plain == null) {
            return RrnMatch.DECRYPT_FAILED;
        }
        if (storedHmac == null || storedHmac.isEmpty()) {
            return RrnMatch.NO_HASH;
        }
        String computed = blindIndexService.hmacRrnUnchecked(plain);
        return storedHmac.equals(computed) ? RrnMatch.MATCH : RrnMatch.MISMATCH;
    }
}
