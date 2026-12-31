package com.sleekydz86.care.signeddocument.dto;

import com.sleekydz86.care.signeddocument.entity.SignMethod;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentFileEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentStatus;
import com.sleekydz86.core.file.document.DocumentFormat;

import java.time.LocalDateTime;
import java.util.List;

public record SignedDocumentResponse(
        Long signedId,
        SignedDocumentKind kind,
        Long sourceId,
        int versionNo,
        Long previousSignedId,
        SignedDocumentStatus status,
        SignMethod signMethod,
        Long signerId,
        String signerName,
        String licenseNumber,
        Long issuedBy,
        String issuerName,
        String institutionName,
        LocalDateTime signedAt,
        String contentSha256,
        LocalDateTime endedAt,
        String endedByName,
        String cancelReason,
        List<File> files
) {

    public record File(DocumentFormat format, boolean original, String sha256, int sizeBytes) {
    }

    public static SignedDocumentResponse of(SignedDocumentEntity document, Long previousSignedId, List<SignedDocumentFileEntity> files,
                                            String endedByName) {
        return new SignedDocumentResponse(document.getSignedId(), document.getDocumentKind(), document.getSourceId(),
                document.getVersionNo(), previousSignedId, document.getStatus(), document.getSignMethod(), document.getSignerId(),
                document.getSignerName(), document.getLicenseNumber(), document.getIssuedBy(), document.getIssuerName(),
                document.getInstitutionName(),
                document.getSignedAt(), document.getContentSha256(), document.getEndedAt(), endedByName,
                document.getCancelReason(), files.stream()
                .map(file -> new File(file.getFileFormat(), file.getFileFormat() == DocumentFormat.PDF,
                        file.getSha256(), file.getSizeBytes()))
                .toList());
    }
}
