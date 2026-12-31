package com.sleekydz86.care.document.entity;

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

@Entity
@Table(name = "medical_documents")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicalDocumentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "document_id")
    private Long documentId;

    @Column(name = "intt_cd", length = 10)
    private String inttCd;

    @Column(name = "patient_no", nullable = false)
    private Long patientNo;

    @Column(name = "encounter_id")
    private Long encounterId;

    @Column(name = "document_type", nullable = false, length = 50)
    private String documentType;

    @Column(name = "current_version", nullable = false)
    private int currentVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DocumentStatus status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static MedicalDocumentEntity create(String inttCd, Long patientNo, Long encounterId, String documentType, Long createdBy) {
        if (inttCd == null || inttCd.isBlank()) {
            throw new IllegalArgumentException("기관 정보 없이는 문서를 만들 수 없습니다.");
        }
        MedicalDocumentEntity document = new MedicalDocumentEntity();
        document.inttCd = inttCd;
        document.patientNo = patientNo;
        document.encounterId = encounterId;
        document.documentType = documentType;
        document.currentVersion = 0;
        document.status = DocumentStatus.ACTIVE;
        document.createdBy = createdBy;
        document.createdAt = LocalDateTime.now();
        return document;
    }

    public int nextVersionNo() {
        return currentVersion + 1;
    }

    public void moveToVersion(int versionNo) {
        this.currentVersion = versionNo;
    }

    public void discard() {
        if (status != DocumentStatus.ACTIVE) {
            throw new IllegalStateException("사용 중인 문서만 폐기할 수 있습니다.");
        }
        this.status = DocumentStatus.DISCARDED;
    }
}
