package com.sleekydz86.core.security.encryption;

import lombok.extern.slf4j.Slf4j;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

@Slf4j
@Service
public class EncryptionService {

    @Value("${encryption.secret-key:}")
    private String secretKeyString;

    @Autowired(required = false)
    private KeyIntegrityGuard keyIntegrityGuard;

    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 16;
    private static final int KEY_LENGTH = 256;

    public String encrypt(String plainText) {
        if (plainText == null || plainText.isEmpty()) {
            return plainText;
        }
        requireKeyIntegrity();
        return encryptUnchecked(plainText);
    }

    String encryptUnchecked(String plainText) {
        try {
            SecretKey secretKey = getSecretKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);

            byte[] iv = new byte[GCM_IV_LENGTH];
            SecureRandom random = new SecureRandom();
            random.nextBytes(iv);

            GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, parameterSpec);

            byte[] encryptedBytes = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

            ByteBuffer byteBuffer = ByteBuffer.allocate(iv.length + encryptedBytes.length);
            byteBuffer.put(iv);
            byteBuffer.put(encryptedBytes);
            return Base64.getEncoder().encodeToString(byteBuffer.array());
        } catch (Exception e) {
            log.error("암호화 실패", e);
            throw new RuntimeException("암호화 실패: " + e.getMessage(), e);
        }
    }

    public String decrypt(String encryptedText) {
        if (encryptedText == null || encryptedText.isEmpty()) {
            return encryptedText;
        }
        requireKeyIntegrity();
        try {
            return decryptUnchecked(encryptedText);
        } catch (Exception e) {
            log.error("복호화 실패", e);
            throw new RuntimeException("복호화 실패: " + e.getMessage(), e);
        }
    }

    public Optional<String> tryDecrypt(String encryptedText) {
        if (encryptedText == null || encryptedText.isEmpty()) {
            return Optional.empty();
        }
        requireKeyIntegrity();
        return Optional.ofNullable(decryptQuietly(encryptedText));
    }

    String decryptOrMark(String encryptedText) {
        requireKeyIntegrity();
        SecretKey secretKey = getSecretKey();
        try {
            return decryptUnchecked(encryptedText, secretKey);
        } catch (AEADBadTagException | IllegalArgumentException | BufferUnderflowException e) {
            log.error("저장된 암호문을 해독하지 못해 그 칸만 해독 불가로 표시합니다. 원인 종류: {}", e.getClass().getSimpleName());
            return UnreadableValue.TEXT;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("암호 기능을 쓸 수 없어 해독하지 못했습니다.", e);
        }
    }

    String decryptQuietly(String encryptedText) {
        try {
            return decryptUnchecked(encryptedText);
        } catch (Exception e) {
            return null;
        }
    }

    private String decryptUnchecked(String encryptedText) throws GeneralSecurityException {
        return decryptUnchecked(encryptedText, getSecretKey());
    }

    private String decryptUnchecked(String encryptedText, SecretKey secretKey) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);

        byte[] decodedBytes = Base64.getDecoder().decode(encryptedText);
        ByteBuffer byteBuffer = ByteBuffer.wrap(decodedBytes);

        byte[] iv = new byte[GCM_IV_LENGTH];
        byteBuffer.get(iv);

        byte[] cipherText = new byte[byteBuffer.remaining()];
        byteBuffer.get(cipherText);

        GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, parameterSpec);

        byte[] decryptedBytes = cipher.doFinal(cipherText);
        return new String(decryptedBytes, StandardCharsets.UTF_8);
    }

    private void requireKeyIntegrity() {
        if (keyIntegrityGuard != null) {
            keyIntegrityGuard.requireEncryption();
        }
    }

    private SecretKey getSecretKey() {
        if (secretKeyString == null || secretKeyString.isEmpty()) {
            throw new IllegalStateException("암호화 키가 설정되지 않았습니다. application.yml에 encryption.secret-key를 설정해주세요.");
        }

        try {
            byte[] keyBytes = Base64.getDecoder().decode(secretKeyString);
            if (keyBytes.length != 32) {
                throw new IllegalStateException("암호화 키는 32바이트(256비트)여야 합니다. 현재: " + keyBytes.length + "바이트");
            }
            return new SecretKeySpec(keyBytes, ALGORITHM);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("암호화 키가 유효한 Base64 형식이 아닙니다.", e);
        }
    }

    public static String generateSecretKey() {
        try {
            KeyGenerator keyGenerator = KeyGenerator.getInstance(ALGORITHM);
            keyGenerator.init(KEY_LENGTH);
            SecretKey secretKey = keyGenerator.generateKey();
            return Base64.getEncoder().encodeToString(secretKey.getEncoded());
        } catch (Exception e) {
            throw new RuntimeException("키 생성 실패", e);
        }
    }
}

