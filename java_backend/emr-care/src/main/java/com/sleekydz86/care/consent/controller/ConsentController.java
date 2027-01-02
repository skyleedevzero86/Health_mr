package com.sleekydz86.care.consent.controller;

import com.sleekydz86.care.consent.dto.CancelRequest;
import com.sleekydz86.care.consent.dto.ConsentResponse;
import com.sleekydz86.care.consent.dto.CorrectRequest;
import com.sleekydz86.care.consent.dto.ExplanationRequest;
import com.sleekydz86.care.consent.dto.IssueRequest;
import com.sleekydz86.care.consent.dto.SignRequest;
import com.sleekydz86.care.consent.service.ConsentService;
import com.sleekydz86.care.document.service.DocumentContent;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "전자동의서")
@RestController
@RequestMapping("/api/consents")
@RequiredArgsConstructor
public class ConsentController {

    private final ConsentService consentService;
    private final DocumentPrintLog documentPrintLog;

    @Operation(summary = "동의서 발급")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> issue(@AuthUser Long userId, @RequestBody IssueRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(consentService.issue(userId, request));
    }

    @Operation(summary = "동의서 설명 내용 저장")
    @PutMapping("/{consentId}/explanation")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> explain(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                   @RequestBody ExplanationRequest request) {
        return ResponseEntity.ok(consentService.recordExplanation(userId, consentId, request));
    }

    @Operation(summary = "동의서 서명",
            description = "동의서를 조회할 때 받은 contentSha256 을 함께 보낸다. 환자가 본 뒤 설명이 바뀌었으면 409 로 거절하므로 다시 확인받아야 한다")
    @PostMapping("/{consentId}/signature")
    @AuthRole({"NURSE", "DOCTOR"})
    public ResponseEntity<ConsentResponse> sign(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                @RequestBody SignRequest request) {
        return ResponseEntity.ok(consentService.sign(userId, consentId, request));
    }

    @Operation(summary = "동의서 확정")
    @PostMapping("/{consentId}/confirm")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> confirm(@AuthUser Long userId, @PathVariable("consentId") Long consentId) {
        return ResponseEntity.ok(consentService.confirm(userId, consentId));
    }

    @Operation(summary = "동의서 정정 취소")
    @PostMapping("/{consentId}/cancellation")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> cancelCorrection(@AuthUser Long userId,
                                                            @PathVariable("consentId") Long consentId,
                                                            @RequestBody CancelRequest request) {
        return ResponseEntity.ok(consentService.cancelCorrection(userId, consentId,
                request == null ? null : request.reason()));
    }

    @Operation(summary = "확정한 동의서의 정정본 만들기")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/{consentId}/corrections")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> correct(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                   @RequestBody CorrectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(consentService.correct(userId, consentId, request == null ? null : request.reason()));
    }

    @Operation(summary = "동의서 상세 조회")
    @GetMapping("/{consentId}")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<ConsentResponse> get(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                               @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.get(userId, consentId, reason));
    }

    @Operation(summary = "동의서 변경 이력 조회")
    @GetMapping("/{consentId}/history")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<List<ConsentResponse>> history(@AuthUser Long userId,
                                                         @PathVariable("consentId") Long consentId,
                                                         @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.history(userId, consentId, reason));
    }

    @Operation(summary = "환자의 동의서 목록 조회")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<List<ConsentResponse>> listByPatient(@AuthUser Long userId,
                                                               @RequestParam("patientNo") Long patientNo,
                                                               @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.listByPatient(userId, patientNo, reason));
    }

    @Operation(summary = "동의서 PDF 내려받기")
    @GetMapping("/{consentId}/pdf")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<byte[]> pdf(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                      @RequestParam(value = "reason", required = false) String reason) {
        DocumentContent document = consentService.pdf(userId, consentId, reason);
        documentPrintLog.recordFile("동의서 " + consentId + "번", "pdf");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"consent-" + consentId + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(document.content());
    }
}
