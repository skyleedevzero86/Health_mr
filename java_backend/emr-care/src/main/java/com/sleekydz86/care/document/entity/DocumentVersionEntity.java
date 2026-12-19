package com.sleekydz86.care.document.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "document_versions", uniqueConstraints = {
        @UniqueConstraint(name = "uk_document_version", columnNames = {"document_id", "version_no"}),
        @UniqueConstraint(name = "uk_document_object_key", columnNames = {"object_key"})
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentVersionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "version_id")
    private Long versionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private MedicalDocumentEntity document;

    @Column(name = "version_no", nullable = false)
    private int versionNo;

    @Column(name = "sha256", nullable = false, length = 64)
    private String sha256;

    @Column(name = "object_key", nullable = false, length = 300)
    private String objectKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "uploaded_by", nullable = false)
    private Long uploadedBy;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private LocalDateTime uploadedAt;

    public static DocumentVersionEntity of(MedicalDocumentEntity document, int versionNo, String sha256,
                                           String objectKey, String contentType, long sizeBytes, Long uploadedBy) {
        DocumentVersionEntity version = new DocumentVersionEntity();
        version.document = document;
        version.versionNo = versionNo;
        version.sha256 = sha256;
        version.objectKey = objectKey;
        version.contentType = contentType;
        version.sizeBytes = sizeBytes;
        version.uploadedBy = uploadedBy;
        version.uploadedAt = LocalDateTime.now();
        return version;
    }
}
