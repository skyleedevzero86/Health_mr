package com.sleekydz86.domain.patient.entity;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.UnreadableValue;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

import java.util.Objects;
import java.util.function.UnaryOperator;

public class PatientBlindIndexListener {

    private final BlindIndexService blindIndexService;

    public PatientBlindIndexListener(BlindIndexService blindIndexService) {
        this.blindIndexService = Objects.requireNonNull(blindIndexService, "blindIndexService");
    }

    @PrePersist
    @PreUpdate
    public void apply(PatientEntity patient) {
        patient.applyBlindIndexes(
                hash(patient.getPatientRrnValue(), patient.getRrnHmac(), blindIndexService::hmacRrn),
                hash(patient.getPatientTelValue(), patient.getTelHmac(), blindIndexService::hmacPhone),
                hash(patient.getPatientEmailValue(), patient.getEmailHmac(), blindIndexService::hmacEmail),
                hash(patient.getPatientPassport(), patient.getPassportHmac(), blindIndexService::hmacPassport));
        if (!UnreadableValue.is(patient.getPatientPassport())) {
            patient.applyPassportEncryptionVersion();
        }
    }

    private static String hash(String value, String saved, UnaryOperator<String> hmac) {
        return UnreadableValue.is(value) ? saved : hmac.apply(value);
    }
}
