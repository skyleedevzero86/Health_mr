package com.sleekydz86.finance.medicalfee.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.finance.medicalfee.dto.MedicalTypeDetailResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalTypeRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalTypeResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalTypeUpdateRequest;
import com.sleekydz86.finance.medicalfee.service.MedicalTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "진료비 항목")
@RestController
@RequestMapping("/api/medicaltype")
@RequiredArgsConstructor
public class MedicalTypeController {

    private final MedicalTypeService medicalTypeService;

    @Operation(summary = "진료비 항목 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> createMedicalType(@Valid @RequestBody MedicalTypeRequest request) {
        MedicalTypeResponse response = medicalTypeService.createMedicalType(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "진료 유형 생성 성공",
                "data", response
        ));
    }

    @Operation(summary = "진료비 항목 상세 조회")
    @GetMapping("/{medicalTypeId}")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getMedicalType(@PathVariable Long medicalTypeId) {
        MedicalTypeDetailResponse response = medicalTypeService.getMedicalTypeDetailById(medicalTypeId);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "진료비 항목 목록 조회")
    @GetMapping
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Page<MedicalTypeResponse>> getAllMedicalTypes(Pageable pageable) {
        Page<MedicalTypeResponse> medicalTypes = medicalTypeService.getAllMedicalTypes(pageable);
        return ResponseEntity.ok(medicalTypes);
    }

    @Operation(summary = "코드로 진료비 항목 조회")
    @GetMapping("/code/{code}")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getMedicalTypeByCode(@PathVariable String code) {
        MedicalTypeResponse response = medicalTypeService.getMedicalTypeByCode(code);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "사용 중인 진료비 항목 조회")
    @GetMapping("/active")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getActiveMedicalTypes() {
        List<MedicalTypeResponse> medicalTypes = medicalTypeService.getActiveMedicalTypes();
        return ResponseEntity.ok(Map.of(
                "message", "활성화된 진료 유형 조회 성공",
                "data", medicalTypes
        ));
    }

    @Operation(summary = "진료비 항목 검색")
    @GetMapping("/search")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> searchMedicalTypes(@RequestParam String keyword) {
        List<MedicalTypeResponse> medicalTypes = medicalTypeService.searchMedicalTypes(keyword);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 검색 성공",
                "data", medicalTypes
        ));
    }

    @Operation(summary = "진료비 항목 수정")
    @PutMapping("/{medicalTypeId}")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> updateMedicalType(
            @PathVariable Long medicalTypeId,
            @Valid @RequestBody MedicalTypeUpdateRequest request) {
        MedicalTypeResponse response = medicalTypeService.updateMedicalType(medicalTypeId, request);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 수정 성공",
                "data", response
        ));
    }

    @Operation(summary = "진료비 항목 삭제")
    @DeleteMapping("/{medicalTypeId}")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteMedicalType(@PathVariable Long medicalTypeId) {
        medicalTypeService.deleteMedicalType(medicalTypeId);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 삭제 성공"
        ));
    }

    @Operation(summary = "진료비 항목 사용 시작")
    @PostMapping("/{medicalTypeId}/activate")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> activateMedicalType(@PathVariable Long medicalTypeId) {
        medicalTypeService.activateMedicalType(medicalTypeId);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 활성화 성공"
        ));
    }

    @Operation(summary = "진료비 항목 사용 중지")
    @PostMapping("/{medicalTypeId}/deactivate")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> deactivateMedicalType(@PathVariable Long medicalTypeId) {
        medicalTypeService.deactivateMedicalType(medicalTypeId);
        return ResponseEntity.ok(Map.of(
                "message", "진료 유형 비활성화 성공"
        ));
    }
}

