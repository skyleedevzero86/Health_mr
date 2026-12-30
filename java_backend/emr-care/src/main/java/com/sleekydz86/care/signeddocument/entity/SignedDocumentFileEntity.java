package com.sleekydz86.care.signeddocument.entity;

import com.sleekydz86.core.file.document.DocumentFormat;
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

@Entity(name = "SignedDocumentFile")
@Table(name = "signed_document_file")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SignedDocumentFileEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "file_id")
    private Long fileId;

    @Column(name = "signed_id", nullable = false, updatable = false)
    private Long signedId;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_format", nullable = false, updatable = false, columnDefinition = "VARCHAR(10)")
    private DocumentFormat fileFormat;

    @Column(name = "object_key", nullable = false, length = 300, updatable = false)
    private String objectKey;

    @Column(name = "sha256", nullable = false, updatable = false, columnDefinition = "CHAR(64)")
    private String sha256;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private int sizeBytes;

    public static SignedDocumentFileEntity of(Long signedId, DocumentFormat format, String objectKey, String sha256, int sizeBytes) {
        SignedDocumentFileEntity file = new SignedDocumentFileEntity();
        file.signedId = signedId;
        file.fileFormat = format;
        file.objectKey = objectKey;
        file.sha256 = sha256;
        file.sizeBytes = sizeBytes;
        return file;
    }
}
