package com.sleekydz86.core.security.keycheck;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RevokedKeyGuard {

    private static final String RESOURCE = "security/revoked-key-fingerprints.txt";

    public RevokedKeyGuard(@Value("${encryption.secret-key:}") String encryptionKey,
                           @Value("${encryption.hmac-key:}") String hmacKey,
                           @Value("${jwt.secret:}") String jwtSecret) {
        Map<String, String> configured = new LinkedHashMap<>();
        configured.put("encryption.secret-key", encryptionKey);
        configured.put("encryption.hmac-key", hmacKey);
        configured.put("jwt.secret", jwtSecret);
        requireNotRevoked(configured, load());
    }

    static void requireNotRevoked(Map<String, String> configured, Set<String> revoked) {
        configured.forEach((name, value) -> {
            if (value != null && !value.isBlank() && isRevoked(value.trim(), revoked)) {
                throw new IllegalStateException("폐기된 키가 설정되어 서비스를 시작하지 않습니다. 설정=" + name);
            }
        });
    }

    private static boolean isRevoked(String value, Set<String> revoked) {
        if (revoked.contains(fingerprint(value))) {
            return true;
        }
        try {
            return revoked.contains(fingerprint(Base64.getDecoder().decode(value)));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    static String fingerprint(String value) {
        return fingerprint(value.getBytes(StandardCharsets.UTF_8));
    }

    static String fingerprint(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("키 지문을 계산할 수 없습니다.", exception);
        }
    }

    static Set<String> load() {
        try {
            Set<String> fingerprints = new ClassPathResource(RESOURCE).getContentAsString(StandardCharsets.UTF_8).lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(Collectors.toUnmodifiableSet());
            if (fingerprints.isEmpty()) {
                throw new IllegalStateException("폐기된 키 목록이 비어 있습니다.");
            }
            return fingerprints;
        } catch (IOException exception) {
            throw new UncheckedIOException("폐기된 키 목록을 읽지 못했습니다.", exception);
        }
    }
}
