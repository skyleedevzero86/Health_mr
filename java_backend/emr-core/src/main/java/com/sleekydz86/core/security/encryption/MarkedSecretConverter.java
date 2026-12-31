package com.sleekydz86.core.security.encryption;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

@Converter
public class MarkedSecretConverter implements AttributeConverter<String, String> {

    public static final String MARK = "enc1:";

    private final EncryptionService encryptionService;

    public MarkedSecretConverter(EncryptionService encryptionService) {
        this.encryptionService = Objects.requireNonNull(encryptionService, "encryptionService");
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return attribute;
        }
        return MARK + encryptionService.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || !dbData.startsWith(MARK)) {
            return dbData;
        }
        return encryptionService.decrypt(dbData.substring(MARK.length()));
    }
}
