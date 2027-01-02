package com.sleekydz86.care.consent.dto;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record ConsentResponse(Long consentId, String status, String templateCode, int templateVersion,
                              Long patientNo, Long treatmentId, Map<String, String> explanationFields,
                              List<StaffEntry> staff, Long explainedBy, LocalDateTime explainedAt,
                              Map<String, Boolean> checks, String signerType, String signerName,
                              String signerRelation, LocalDateTime signedAt, Long confirmedBy,
                              LocalDateTime confirmedAt, Long documentId, String pdfSha256,
                              Long correctsConsentId, String correctionReason, LocalDateTime issuedAt, String contentSha256) {

    public static ConsentResponse of(ConsentInstanceEntity consent, Map<String, String> explanationFields,
                                     List<StaffEntry> staff, Map<String, Boolean> checks,
                                     String contentSha256) {
        return new ConsentResponse(consent.getConsentId(), consent.getStatus().name(), consent.getTemplateCode(),
                consent.getTemplateVersion(), consent.getPatientNo(), consent.getTreatmentId(), explanationFields,
                staff, consent.getExplainedBy(), consent.getExplainedAt(), checks, consent.getSignerType(),
                consent.getSignerName(), consent.getSignerRelation(), consent.getSignedAt(),
                consent.getConfirmedBy(), consent.getConfirmedAt(), consent.getDocumentId(),
                consent.getPdfSha256(), consent.getCorrectsConsentId(), consent.getCorrectionReason(),
                consent.getIssuedAt(), contentSha256);
    }
}
