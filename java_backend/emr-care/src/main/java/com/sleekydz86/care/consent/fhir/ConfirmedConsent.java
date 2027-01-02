package com.sleekydz86.care.consent.fhir;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;

import java.time.LocalDateTime;

public record ConfirmedConsent(ConsentInstanceEntity consent, String sha256, String contentType, long sizeBytes,
                               LocalDateTime storedAt) {
}
