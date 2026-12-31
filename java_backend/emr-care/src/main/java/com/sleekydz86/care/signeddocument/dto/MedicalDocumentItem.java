package com.sleekydz86.care.signeddocument.dto;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;

import java.time.LocalDateTime;

public record MedicalDocumentItem(
        SignedDocumentKind kind,
        Long sourceId,
        String sourceStatus,
        Long treatmentId,
        Long patientNo,
        String patientName,
        Long doctorId,
        String doctorName,
        LocalDateTime writtenAt,
        Long signedId,
        Integer versionNo,
        MedicalDocumentState state,
        LocalDateTime signedAt,
        LocalDateTime endedAt,
        String cancelReason,
        String issuerName
) {
}
