package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.dto.StaffEntry;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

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
        String correctionReason,
        Form form) {

    public ConsentPdfModel(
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
        this(title, templateCode, templateVersion, bodyText, patientName, patientNo, treatmentId, explanation, staff, checks, doctorName, explainedAt, signerType, signerName, signerRelation, signedAt, signaturePng, confirmedAt, consentId, correctsConsentId, correctionReason, null);
    }

    public record Form(String institutionName, String gender, String maskedRrn, String address,
                       Map<String, String> values, List<Line> history) {

        String value(String key) {
            return values.getOrDefault(key, "");
        }
    }

    public record Line(String label, String value) {
    }

    public record CheckLine(String text, boolean required, boolean answered) {
    }
}
