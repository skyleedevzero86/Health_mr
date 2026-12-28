package com.sleekydz86.care.document.controller;

import com.sleekydz86.care.document.service.DocumentContent;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Tag(name = "의료 문서")
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentPrintLog printLog;

    @Operation(summary = "의료 문서 올리기",
            description = "파일 내용을 요청 본문에 그대로 담고 형식은 Content-Type 으로 알린다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"MEDICAL_RECORDS", "STAFF"})
    public ResponseEntity<DocumentUploadResponse> upload(
            @AuthUser Long userId,
            @RequestParam("patientNo") Long patientNo,
            @RequestParam(value = "encounterId", required = false) Long encounterId,
            @RequestParam("documentType") String documentType,
            @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType,
            @RequestBody byte[] content) {
        var version = documentService.upload(patientNo, encounterId, documentType, baseType(contentType), content, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(DocumentUploadResponse.from(version));
    }

    @Operation(summary = "의료 문서의 새 버전 올리기",
            description = "파일 내용을 요청 본문에 그대로 담는다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/{documentId}/versions")
    @AuthRole({"MEDICAL_RECORDS", "STAFF"})
    public ResponseEntity<DocumentUploadResponse> uploadNewVersion(
            @AuthUser Long userId,
            @PathVariable("documentId") Long documentId,
            @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType,
            @RequestBody byte[] content) {
        var version = documentService.uploadNewVersion(documentId, baseType(contentType), content, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(DocumentUploadResponse.from(version));
    }

    @Operation(summary = "의료 문서 내려받기")
    @GetMapping("/{documentId}")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<byte[]> read(
            @AuthUser Long userId,
            @PathVariable("documentId") Long documentId,
            @RequestParam(value = "version", required = false) Integer version,
            @RequestParam(value = "reason", required = false) String reason) {
        DocumentContent document = documentService.read(userId, documentId, version, reason);
        printLog.recordFile("의료 문서 " + documentId + "번 버전 " + document.versionNo(), document.contentType());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"document-" + documentId + "-v" + document.versionNo() + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(document.content());
    }

    private static String baseType(String contentType) {
        return contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
    }
}
