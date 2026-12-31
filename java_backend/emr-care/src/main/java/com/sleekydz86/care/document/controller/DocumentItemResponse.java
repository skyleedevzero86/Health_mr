package com.sleekydz86.care.document.controller;

import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record DocumentItemResponse(
        @Schema(description = "문서 번호") Long documentId,
        @Schema(description = "환자 번호") Long patientNo,
        @Schema(description = "연결한 진료 번호") Long encounterId,
        @Schema(description = "문서 종류") String documentType,
        @Schema(description = "최신 버전 번호") int currentVersion,
        @Schema(description = "올린 시각") LocalDateTime createdAt) {

    static DocumentItemResponse from(MedicalDocumentEntity document) {
        return new DocumentItemResponse(document.getDocumentId(), document.getPatientNo(), document.getEncounterId(),
                document.getDocumentType(), document.getCurrentVersion(), document.getCreatedAt());
    }
}
