package com.sleekydz86.core.security.encryption;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.sleekydz86.core.security.keycheck.KeyIntegrityException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

@Converter
@Component
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    private static ApplicationContext applicationContext;

    @Autowired
    public void setApplicationContext(ApplicationContext applicationContext) {
        EncryptedStringConverter.applicationContext = applicationContext;
    }

    private EncryptionService getEncryptionService() {
        if (applicationContext == null) {
            throw new IllegalStateException("ApplicationContext가 초기화되지 않았습니다.");
        }
        return applicationContext.getBean(EncryptionService.class);
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return attribute;
        }
        try {
            return getEncryptionService().encrypt(attribute);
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
            return getEncryptionService().decrypt(dbData);
        } catch (KeyIntegrityException e) {
            throw e;
        } catch (Exception e) {
            return dbData;
        }
    }
}

