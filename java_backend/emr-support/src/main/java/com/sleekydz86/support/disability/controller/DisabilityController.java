package com.sleekydz86.support.disability.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.disability.dto.DisabilityRegisterRequest;
import com.sleekydz86.support.disability.dto.DisabilityResponse;
import com.sleekydz86.support.disability.dto.DisabilityUpdateRequest;
import com.sleekydz86.support.disability.dto.DisabilityWithCareInstitutionResponse;
import com.sleekydz86.support.disability.entity.DisabilityEntity;
import com.sleekydz86.support.disability.service.DisabilityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "장애 정보")
@RestController
@RequestMapping("/api/disability")
@RequiredArgsConstructor
public class DisabilityController {

    private static final String READ_RULE = "누가 봤는지 조회 기록을 남기며 기록을 남기지 못하면 자료를 주지 않는다.";
    private static final String REASON = "조회 사유. 적지 않아도 되며 200자까지 적는다";

    private final DisabilityService disabilityService;

    @Operation(summary = "장애 정보 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> registerDisability(
            @RequestBody DisabilityRegisterRequest request) {
        DisabilityEntity responseData = disabilityService.registerDisability(request);
        
        String patientName = responseData.getPatientEntity() != null 
                ? responseData.getPatientEntity().getPatientName() 
                : "Unknown";

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "등록 성공",
                "patientName", patientName,
                "data", disabilityService.toResponse(responseData)
        ));
    }

    @Operation(summary = "환자의 장애 정보 조회", description = READ_RULE)
    @GetMapping("/read/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> viewDisability(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        DisabilityResponse disabilityResponse = disabilityService.readDisability(userId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", disabilityResponse
        ));
    }

    @Operation(summary = "장애 정보 전체 조회", description = READ_RULE)
    @GetMapping("/read/all")
    @AuthRole(roles = {"MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getAllDisabilityInfo(
            @AuthUser Long userId,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        List<DisabilityResponse> disabilityResponses = disabilityService.readDisabilities(userId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "전체 조회 성공",
                "data", disabilityResponses
        ));
    }

    @Operation(summary = "장애 정보 수정")
    @PostMapping("/update/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> updateDisability(
            @PathVariable Long patientNo,
            @RequestBody DisabilityUpdateRequest request) {
        DisabilityEntity updatedData = disabilityService.updateDisability(patientNo, request);
        return ResponseEntity.ok(Map.of(
                "message", "수정 성공",
                "data", disabilityService.toResponse(updatedData)
        ));
    }

    @Operation(summary = "장애 정보 삭제")
    @PostMapping("/delete/{patientNo}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteDisability(@PathVariable Long patientNo) {
        DisabilityResponse deletedDisability = disabilityService.deleteDisability(patientNo);
        return ResponseEntity.ok(Map.of(
                "message", "삭제 성공",
                "deletedDisability", deletedDisability
        ));
    }

    @Operation(summary = "장애 정보와 추천 기관 조회", description = READ_RULE)
    @GetMapping("/{patientNo}/recommendations")
    @AuthRole(roles = {"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getDisabilityWithRecommendations(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @Parameter(description = REASON) @RequestParam(value = "reason", required = false) String reason) {
        DisabilityWithCareInstitutionResponse response =
            disabilityService.readDisabilityWithRecommendations(userId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
            "message", "조회 성공",
            "data", response
        ));
    }
}

