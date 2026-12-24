package com.sleekydz86.support.examination.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.RequestParam;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.support.examination.dto.ExaminationRegisterRequest;
import com.sleekydz86.support.examination.dto.ExaminationResponse;
import com.sleekydz86.support.examination.dto.ExaminationUpdateRequest;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.service.ExaminationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "검사 항목")
@RestController
@RequestMapping("/api/examination")
@RequiredArgsConstructor
public class ExaminationController {

    private final ExaminationService examinationService;

    @Operation(summary = "검사 항목 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> registerExamination(@Valid @RequestBody ExaminationRegisterRequest request) {
        ExaminationEntity responseData = examinationService.registerExamination(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "등록 성공",
                "data", responseData
        ));
    }

    @Operation(summary = "검사 항목 상세 조회")
    @GetMapping("/read/{examinationId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> viewExamination(@PathVariable Long examinationId) {
        ExaminationResponse examinationResponse = examinationService.readExamination(examinationId);
        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", examinationResponse
        ));
    }

    @Operation(summary = "장비로 검사 항목 조회")
    @GetMapping("/read/equipment/{equipmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getExaminationByEquipmentId(@PathVariable("equipmentId") Long equipmentId) {
        List<ExaminationResponse> examinationResponses = examinationService.readExaminationByEquipmentId(equipmentId);
        return ResponseEntity.ok(Map.of(
                "message", "장비별 조회 성공",
                "data", examinationResponses
        ));
    }

    @Operation(summary = "검사 항목 전체 조회")
    @GetMapping("/read/all")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getAllExaminationInfo() {
        List<ExaminationResponse> examinationResponses = examinationService.readAllExamination();
        return ResponseEntity.ok(Map.of(
                "message", "전체 조회 성공",
                "data", examinationResponses
        ));
    }

    @Operation(summary = "검사 항목 수정")
    @PostMapping("/update/{examinationId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> updateExamination(
            @PathVariable Long examinationId,
            @Valid @RequestBody ExaminationUpdateRequest request) {
        ExaminationEntity updatedData = examinationService.updateExamination(examinationId, request);
        return ResponseEntity.ok(Map.of(
                "message", "수정 성공",
                "data", updatedData
        ));
    }

    @Operation(summary = "검사 항목 삭제")
    @PostMapping("/delete/{examinationId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteExamination(@AuthUser Long actorId, @PathVariable Long examinationId,
                                                                  @RequestParam(required = false) String reason) {
        ExaminationResponse deletedExamination = examinationService.deleteExamination(actorId, examinationId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "삭제 성공",
                "deletedExamination", deletedExamination
        ));
    }
}

