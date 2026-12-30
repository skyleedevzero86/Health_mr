package com.sleekydz86.care.signeddocument.controller;

import com.sleekydz86.care.signeddocument.dto.SignedDocumentCancelRequest;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentRequest;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentResponse;
import com.sleekydz86.care.signeddocument.dto.SignedPreviewResponse;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.service.SignedDocumentCancelService;
import com.sleekydz86.care.signeddocument.service.SignedDocumentService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentFormat;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Tag(name = "서명한 의료 문서")
@RestController
@RequestMapping("/api/signed-documents")
@RequiredArgsConstructor
public class SignedDocumentController {

    private final SignedDocumentService documentService;
    private final SignedDocumentCancelService cancelService;

    @Operation(summary = "서명 전 미리보기",
            description = "담당 의사 본인만 볼 수 있다. 발급을 막는 까닭과 쪽마다의 그림을 준다. 그림에는 미서명 표시가 들어간다")
    @GetMapping("/preview")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<SignedPreviewResponse> preview(@AuthUser Long userId, @RequestParam("kind") SignedDocumentKind kind,
                                                         @RequestParam("sourceId") Long sourceId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(documentService.preview(userId, kind, sourceId));
    }

    @Operation(summary = "서명하고 정식 발급",
            description = "담당 의사 본인의 등록한 서명과 면허번호가 있어야 한다. 미리보기 뒤에 내용이나 서명이 바뀌었거나 같은 내용으로 이미 발급했으면 409 를 준다. "
                    + "PDF 가 발급 원본이고 워드와 한글은 서명이 없는 편집용 사본이다. 그림 서명이며 인증서 전자서명이 아니다")
    @ApiResponse(responseCode = "201", description = "발급됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<SignedDocumentResponse> issue(@AuthUser Long userId, @Valid @RequestBody SignedDocumentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(documentService.issue(userId, request));
    }

    @Operation(summary = "발급 이력 조회", description = "취소한 문서와 예전 판도 나온다. 처방전은 의사와 간호사와 약사와 관리자가 보고 소견서와 진단서는 의사와 간호사와 원무와 관리자가 본다")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST", "STAFF", "ADMIN"})
    public ResponseEntity<List<SignedDocumentResponse>> list(@AuthUser Long userId, @RequestParam("kind") SignedDocumentKind kind,
                                                             @RequestParam("sourceId") Long sourceId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(documentService.list(userId, kind, sourceId));
    }

    @Operation(summary = "발급한 문서 보기",
            description = "보관한 PDF 를 쪽마다 그림으로 준다. 취소했거나 새 판으로 바뀐 문서에는 그 표시를 넣는다. 조회 기록을 남긴다")
    @GetMapping("/{signedId}/pages")
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST", "STAFF", "ADMIN"})
    public ResponseEntity<List<byte[]>> pages(@AuthUser Long userId, @PathVariable("signedId") Long signedId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(documentService.pages(userId, signedId));
    }

    @Operation(summary = "발급한 문서 받기",
            description = "처음 발급할 때 보관한 파일을 그대로 준다. format 은 pdf 나 docx 나 hwp 이다. "
                    + "취소했거나 새 판으로 바뀌었거나 파일이 발급한 것과 다르면 주지 않는다. 출력 기록을 남긴다")
    @GetMapping("/{signedId}/file")
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST", "STAFF", "ADMIN"})
    public ResponseEntity<byte[]> file(@AuthUser Long userId, @PathVariable("signedId") Long signedId,
                                       @RequestParam(value = "format", defaultValue = "pdf") String format) {
        SignedDocumentService.FileContent file = documentService.file(userId, signedId, DocumentFormat.of(format));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.format().contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.content());
    }

    @Operation(summary = "발급한 문서 취소",
            description = "이 병원에서 근무하는 의사가 사유를 적어 취소한다. 취소한 사람과 시각이 남고 그 뒤에는 조회만 된다")
    @ApiResponse(responseCode = "204", description = "취소됨")
    @PostMapping("/{signedId}/cancel")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<Void> cancel(@AuthUser Long userId, @PathVariable("signedId") Long signedId,
                                       @Valid @RequestBody SignedDocumentCancelRequest request) {
        cancelService.cancel(userId, signedId, request.reason());
        return ResponseEntity.noContent().build();
    }
}
