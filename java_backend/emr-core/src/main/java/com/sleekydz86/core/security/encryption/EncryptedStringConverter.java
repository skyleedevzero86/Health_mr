package com.sleekydz86.core.security.encryption;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.sleekydz86.core.security.keycheck.KeyIntegrityException;

import java.util.Objects;

@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    private final EncryptionService encryptionService;

    public EncryptedStringConverter(EncryptionService encryptionService) {
        this.encryptionService = Objects.requireNonNull(encryptionService, "encryptionService");
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return attribute;
        }
        try {
            return encryptionService.encrypt(attribute);
        } catch (Exception e) {
            throw new RuntimeException("암호화 실패", e);
        }
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isEmpty()) {
            return dbData;
        }
        try {
            return encryptionService.decrypt(dbData);
        } catch (KeyIntegrityException e) {
            throw e;
        } catch (Exception e) {
            return dbData;
        }
    }
}
