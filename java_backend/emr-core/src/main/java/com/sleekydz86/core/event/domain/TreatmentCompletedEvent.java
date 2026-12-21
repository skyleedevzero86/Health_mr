package com.sleekydz86.core.event.domain;

import java.time.LocalDateTime;
import java.util.UUID;

public record TreatmentCompletedEvent(
        Long treatmentId,
        Long patientNo,
        String treatmentType,
        String institutionCode
) implements DomainEvent {

    public TreatmentCompletedEvent(Long treatmentId, Long patientNo, String treatmentType) {
        this(treatmentId, patientNo, treatmentType, null);
    }

    @Override
    public UUID getEventId() {
        return UUID.randomUUID();
    }

    @Override
    public LocalDateTime getOccurredAt() {
        return LocalDateTime.now();
    }

    @Override
    public String getEventType() {
        return "TreatmentCompleted";
    }
}