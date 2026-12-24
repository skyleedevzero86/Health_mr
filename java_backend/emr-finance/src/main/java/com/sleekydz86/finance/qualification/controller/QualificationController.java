package com.sleekydz86.finance.qualification.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.qualification.service.QualificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.util.Map;

@Tag(name = "보험 자격")
@RestController
@RequestMapping("/api/qualification")
@RequiredArgsConstructor
public class QualificationController {

    private final QualificationService qualificationService;

    @Operation(summary = "환자의 보험 자격 전체 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public Mono<ResponseEntity<Map<String, Object>>> getAllQualifications(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        return qualificationService.readAllQualifications(userId, patientNo, reason)
                .map(response -> ResponseEntity.ok(Map.of(
                        "message", "자격 정보 조회 성공",
                        "patientNo", patientNo,
                        "data", response
                )))
                .onErrorReturn(ResponseEntity.badRequest().body(Map.of(
                        "error", "자격 정보 조회 실패"
                )));
    }

    @Operation(summary = "건강보험 자격 조회")
    @GetMapping("/patient/{patientNo}/health-insurance")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public Mono<ResponseEntity<Map<String, Object>>> getHealthInsurance(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        return qualificationService.readHealthInsurance(userId, patientNo, reason)
                .map(response -> ResponseEntity.ok(Map.of(
                        "message", "건강보험 자격 조회 성공",
                        "patientNo", patientNo,
                        "data", response
                )))
                .onErrorReturn(ResponseEntity.badRequest().body(Map.of(
                        "error", "건강보험 자격 조회 실패"
                )));
    }

    @Operation(summary = "의료급여 자격 조회")
    @GetMapping("/patient/{patientNo}/medical-assistance")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public Mono<ResponseEntity<Map<String, Object>>> getMedicalAssistance(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        return qualificationService.readMedicalAssistance(userId, patientNo, reason)
                .map(response -> ResponseEntity.ok(Map.of(
                        "message", "의료급여 자격 조회 성공",
                        "patientNo", patientNo,
                        "data", response
                )))
                .onErrorReturn(ResponseEntity.badRequest().body(Map.of(
                        "error", "의료급여 자격 조회 실패"
                )));
    }

    @Operation(summary = "기초생활수급 자격 조회")
    @GetMapping("/patient/{patientNo}/basic-livelihood")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public Mono<ResponseEntity<Map<String, Object>>> getBasicLivelihood(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        return qualificationService.readBasicLivelihood(userId, patientNo, reason)
                .map(response -> ResponseEntity.ok(Map.of(
                        "message", "기초생활수급자 자격 조회 성공",
                        "patientNo", patientNo,
                        "data", response
                )))
                .onErrorReturn(ResponseEntity.badRequest().body(Map.of(
                        "error", "기초생활수급자 자격 조회 실패"
                )));
    }
}

