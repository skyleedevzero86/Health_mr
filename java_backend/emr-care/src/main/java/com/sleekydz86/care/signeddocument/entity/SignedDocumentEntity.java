package com.sleekydz86.care.signeddocument.entity;

import com.sleekydz86.core.file.document.PaperSheet;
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

@Entity(name = "SignedDocument")
@Table(name = "signed_document")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SignedDocumentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "signed_id")
    private Long signedId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_kind", nullable = false, updatable = false, columnDefinition = "VARCHAR(20)")
    private SignedDocumentKind documentKind;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @Column(name = "version_no", nullable = false, updatable = false)
    private int versionNo;

    @Column(name = "patient_no", nullable = false, updatable = false)
    private Long patientNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "VARCHAR(12)")
    private SignedDocumentStatus status;

    @Column(name = "active_source", length = 60)
    private String activeSource;

    @Column(name = "content_sha256", nullable = false, updatable = false, columnDefinition = "CHAR(64)")
    private String contentSha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "sign_method", nullable = false, updatable = false, columnDefinition = "VARCHAR(12)")
    private SignMethod signMethod;

    @Column(name = "signature_id", updatable = false)
    private Long signatureId;

    @Column(name = "signer_id", updatable = false)
    private Long signerId;

    @Column(name = "signer_name", length = 50, updatable = false)
    private String signerName;

    @Column(name = "license_number", length = 20, updatable = false)
    private String licenseNumber;

    @Column(name = "issued_by", nullable = false, updatable = false)
    private Long issuedBy;

    @Column(name = "issuer_name", nullable = false, length = 50, updatable = false)
    private String issuerName;

    @Column(name = "institution_name", nullable = false, length = 100, updatable = false)
    private String institutionName;

    @Column(name = "institution_address", length = 200, updatable = false)
    private String institutionAddress;

    @Column(name = "institution_tel", length = 20, updatable = false)
    private String institutionTel;

    @Column(name = "signed_at", nullable = false, updatable = false)
    private LocalDateTime signedAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "ended_by")
    private Long endedBy;

    @Column(name = "cancel_reason", length = 200)
    private String cancelReason;

    public static SignedDocumentEntity issue(String inttCd, SignedDocumentKind kind, Long sourceId, int versionNo,
                                             Long patientNo, PaperSheet sheet, Long signatureId, Long issuerId,
                                             String issuerName, LocalDateTime signedAt) {
        if (kind.signed() != (signatureId != null)) {
            throw new IllegalArgumentException("서명 정보가 문서 종류와 맞지 않습니다.");
        }
        SignedDocumentEntity document = new SignedDocumentEntity();
        document.inttCd = inttCd;
        document.documentKind = kind;
        document.sourceId = sourceId;
        document.versionNo = versionNo;
        document.patientNo = patientNo;
        document.status = SignedDocumentStatus.ISSUED;
        document.activeSource = sourceKey(inttCd, kind, sourceId);
        document.contentSha256 = sheet.contentSha256();
        document.signMethod = kind.signed() ? SignMethod.IMAGE : SignMethod.NONE;
        document.issuedBy = issuerId;
        document.issuerName = issuerName;
        if (kind.signed()) {
            document.signatureId = signatureId;
            document.signerId = issuerId;
            document.signerName = sheet.signer().name();
            document.licenseNumber = sheet.signer().license();
        }
        document.institutionName = sheet.signer().institution();
        document.institutionAddress = sheet.signer().address();
        document.institutionTel = sheet.signer().tel();
        document.signedAt = signedAt;
        return document;
    }

    public static String sourceKey(String inttCd, SignedDocumentKind kind, Long sourceId) {
        return inttCd + ":" + kind + ":" + sourceId;
    }

    public void supersede(Long actorId, String reason) {
        end(SignedDocumentStatus.SUPERSEDED, actorId);
        cancelReason = reason;
    }

    public void cancel(Long actorId, String reason) {
        end(SignedDocumentStatus.CANCELLED, actorId);
        cancelReason = reason;
    }

    private void end(SignedDocumentStatus next, Long actorId) {
        if (status != SignedDocumentStatus.ISSUED) {
            throw new IllegalStateException("이미 끝난 문서입니다.");
        }
        status = next;
        activeSource = null;
        endedAt = LocalDateTime.now();
        endedBy = actorId;
    }
}
