package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.dto.StaffEntry;

import java.time.LocalDateTime;
import java.util.List;

public record ConsentPdfModel(
        String title,
        String templateCode,
        int templateVersion,
        String bodyText,
        String patientName,
        Long patientNo,
        Long treatmentId,
        List<Line> explanation,
        List<StaffEntry> staff,
        List<CheckLine> checks,
        String doctorName,
        LocalDateTime explainedAt,
        String signerType,
        String signerName,
        String signerRelation,
        LocalDateTime signedAt,
        byte[] signaturePng,
        LocalDateTime confirmedAt,
        Long consentId,
        Long correctsConsentId,
        String correctionReason) {

    public record Line(String label, String value) {
    }

    public record CheckLine(String text, boolean required, boolean answered) {
    }
}
