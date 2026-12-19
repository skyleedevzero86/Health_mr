package com.sleekydz86.care.consent.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "ConsentInstance")
@Table(name = "consent_instances")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsentInstanceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "consent_id")
    private Long consentId;

    @Column(name = "template_id", nullable = false)
    private Long templateId;

    @Column(name = "template_code", nullable = false, length = 40)
    private String templateCode;

    @Column(name = "template_version", nullable = false)
    private int templateVersion;

    @Column(name = "patient_no", nullable = false)
    private Long patientNo;

    @Column(name = "treatment_id")
    private Long treatmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ConsentStatus status;

    @Column(name = "explanation_json", columnDefinition = "TEXT")
    private String explanationJson;

    @Column(name = "explained_by")
    private Long explainedBy;

    @Column(name = "explained_at")
    private LocalDateTime explainedAt;

    @Column(name = "checks_json", columnDefinition = "TEXT")
    private String checksJson;

    @Column(name = "signer_type", length = 20)
    private String signerType;

    @Column(name = "signer_name", length = 100)
    private String signerName;

    @Column(name = "signer_relation", length = 50)
    private String signerRelation;

    @Column(name = "signed_by")
    private Long signedBy;

    @Column(name = "signed_at")
    private LocalDateTime signedAt;

    @Column(name = "confirmed_by")
    private Long confirmedBy;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "document_id")
    private Long documentId;

    @Column(name = "document_version")
    private Integer documentVersion;

    @Column(name = "pdf_sha256", length = 64)
    private String pdfSha256;

    @Column(name = "corrects_consent_id")
    private Long correctsConsentId;

    @Column(name = "correction_reason", length = 200)
    private String correctionReason;

    @Column(name = "issued_by", nullable = false)
    private Long issuedBy;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private LocalDateTime issuedAt;

    public static ConsentInstanceEntity issue(ConsentTemplateEntity template, Long patientNo, Long treatmentId,
                                              Long issuedBy, Long correctsConsentId, String correctionReason) {
        ConsentInstanceEntity consent = new ConsentInstanceEntity();
        consent.templateId = template.getTemplateId();
        consent.templateCode = template.getTemplateCode();
        consent.templateVersion = template.getVersionNo();
        consent.patientNo = patientNo;
        consent.treatmentId = treatmentId;
        consent.status = ConsentStatus.ISSUED;
        consent.correctsConsentId = correctsConsentId;
        consent.correctionReason = correctionReason;
        consent.issuedBy = issuedBy;
        consent.issuedAt = LocalDateTime.now();
        return consent;
    }
}
