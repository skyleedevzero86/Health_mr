package com.sleekydz86.domain.patient.entity;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

import java.util.Objects;

public class PatientBlindIndexListener {

    private final BlindIndexService blindIndexService;

    public PatientBlindIndexListener(BlindIndexService blindIndexService) {
        this.blindIndexService = Objects.requireNonNull(blindIndexService, "blindIndexService");
    }

    @PrePersist
    @PreUpdate
    public void apply(PatientEntity patient) {
        patient.applyBlindIndexes(
                blindIndexService.hmacRrn(patient.getPatientRrnValue()),
                blindIndexService.hmacPhone(patient.getPatientTelValue()),
                blindIndexService.hmacEmail(patient.getPatientEmailValue()),
                blindIndexService.hmacPassport(patient.getPatientPassport()));
        patient.applyPassportEncryptionVersion();
    }
}
