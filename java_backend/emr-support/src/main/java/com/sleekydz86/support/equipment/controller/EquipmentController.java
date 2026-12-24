package com.sleekydz86.support.equipment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.support.equipment.dto.EquipmentRegisterRequest;
import com.sleekydz86.support.equipment.dto.EquipmentResponse;
import com.sleekydz86.support.equipment.dto.EquipmentUpdateRequest;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.service.EquipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "의료 장비")
@RestController
@RequestMapping("/api/equipment")
@RequiredArgsConstructor
public class EquipmentController {

    private final EquipmentService equipmentService;

    @Operation(summary = "의료 장비 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> registerEquipment(@RequestBody EquipmentRegisterRequest request) {
        EquipmentEntity responseData = equipmentService.registerEquipment(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "등록 성공",
                "data", responseData
        ));
    }

    @Operation(summary = "의료 장비 상세 조회")
    @GetMapping("/read/{equipmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> viewEquipment(@PathVariable Long equipmentId) {
        EquipmentResponse equipmentResponse = equipmentService.readEquipment(equipmentId);
        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", equipmentResponse
        ));
    }

    @Operation(summary = "이름으로 의료 장비 조회")
    @GetMapping("/read/name/{equipmentName}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getEquipmentByEquipmentName(@PathVariable String equipmentName) {
        List<EquipmentResponse> equipmentResponses = equipmentService.readEquipmentByEquipmentName(equipmentName);
        return ResponseEntity.ok(Map.of(
                "message", "장비명 조회 성공",
                "data", equipmentResponses
        ));
    }

    @Operation(summary = "의료 장비 전체 조회")
    @GetMapping("/read/all")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<Map<String, Object>> getAllEquipmentInfo() {
        List<EquipmentResponse> equipmentResponses = equipmentService.readAllEquipment();
        return ResponseEntity.ok(Map.of(
                "message", "전체 조회 성공",
                "data", equipmentResponses
        ));
    }

    @Operation(summary = "의료 장비 수정")
    @PostMapping("/update/{equipmentId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> updateEquipment(
            @PathVariable Long equipmentId,
            @RequestBody EquipmentUpdateRequest request) {
        EquipmentEntity updatedData = equipmentService.updateEquipment(equipmentId, request);
        return ResponseEntity.ok(Map.of(
                "message", "수정 성공",
                "data", updatedData
        ));
    }

    @Operation(summary = "의료 장비 삭제")
    @PostMapping("/delete/{equipmentId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteEquipment(@PathVariable Long equipmentId) {
        EquipmentResponse deletedEquipment = equipmentService.deleteEquipment(equipmentId);
        return ResponseEntity.ok(Map.of(
                "message", "삭제 성공",
                "deletedEquipment", deletedEquipment
        ));
    }
}