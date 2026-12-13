package com.sleekydz86.care.document.controller;

import com.sleekydz86.care.document.entity.DocumentVersionEntity;

public record DocumentUploadResponse(Long documentId, int versionNo, String sha256, String contentType, long sizeBytes) {

    public static DocumentUploadResponse from(DocumentVersionEntity version) {
        return new DocumentUploadResponse(
                version.getDocument().getDocumentId(),
                version.getVersionNo(),
                version.getSha256(),
                version.getContentType(),
                version.getSizeBytes());
    }
}
