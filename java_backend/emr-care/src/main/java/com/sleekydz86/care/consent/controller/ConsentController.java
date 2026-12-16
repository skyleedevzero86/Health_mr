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

@RestController
@RequestMapping("/api/consents")
@RequiredArgsConstructor
public class ConsentController {

    private final ConsentService consentService;

    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> issue(@AuthUser Long userId, @RequestBody IssueRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(consentService.issue(userId, request));
    }

    @PutMapping("/{consentId}/explanation")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> explain(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                   @RequestBody ExplanationRequest request) {
        return ResponseEntity.ok(consentService.recordExplanation(userId, consentId, request));
    }

    @PostMapping("/{consentId}/signature")
    @AuthRole({"NURSE", "DOCTOR"})
    public ResponseEntity<ConsentResponse> sign(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                @RequestBody SignRequest request) {
        return ResponseEntity.ok(consentService.sign(userId, consentId, request));
    }

    @PostMapping("/{consentId}/confirm")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> confirm(@AuthUser Long userId, @PathVariable("consentId") Long consentId) {
        return ResponseEntity.ok(consentService.confirm(userId, consentId));
    }

    @PostMapping("/{consentId}/cancellation")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> cancelCorrection(@AuthUser Long userId,
                                                            @PathVariable("consentId") Long consentId,
                                                            @RequestBody CancelRequest request) {
        return ResponseEntity.ok(consentService.cancelCorrection(userId, consentId,
                request == null ? null : request.reason()));
    }

    @PostMapping("/{consentId}/corrections")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<ConsentResponse> correct(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                                   @RequestBody CorrectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(consentService.correct(userId, consentId, request == null ? null : request.reason()));
    }

    @GetMapping("/{consentId}")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<ConsentResponse> get(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                               @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.get(userId, consentId, reason));
    }

    @GetMapping("/{consentId}/history")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<List<ConsentResponse>> history(@AuthUser Long userId,
                                                         @PathVariable("consentId") Long consentId,
                                                         @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.history(userId, consentId, reason));
    }

    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<List<ConsentResponse>> listByPatient(@AuthUser Long userId,
                                                               @RequestParam("patientNo") Long patientNo,
                                                               @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(consentService.listByPatient(userId, patientNo, reason));
    }

    @GetMapping("/{consentId}/pdf")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<byte[]> pdf(@AuthUser Long userId, @PathVariable("consentId") Long consentId,
                                      @RequestParam(value = "reason", required = false) String reason) {
        DocumentContent document = consentService.pdf(userId, consentId, reason);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"consent-" + consentId + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(document.content());
    }
}
