package com.sleekydz86.finance.contract.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.contract.dto.ContractRelayDetailResponse;
import com.sleekydz86.finance.contract.dto.ContractRelayRequest;
import com.sleekydz86.finance.contract.dto.ContractRelayResponse;
import com.sleekydz86.finance.contract.dto.ContractRelayUpdateRequest;
import com.sleekydz86.finance.contract.service.ContractRelayService;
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

@Tag(name = "계약처 환자 연결")
@RestController
@RequestMapping("/api/contract/relay")
@RequiredArgsConstructor
public class ContractRelayController {

    private final ContractRelayService contractRelayService;

    @Operation(summary = "환자를 계약처에 연결")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> createContractRelay(
            @Valid @RequestBody ContractRelayRequest request) {
        ContractRelayResponse response = contractRelayService.createContractRelay(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "연결 생성 성공",
                "data", response
        ));
    }

    @Operation(summary = "연결 상세 조회")
    @GetMapping("/{contractRelayId}")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> getContractRelay(
            @AuthUser Long userId,
            @PathVariable Long contractRelayId,
            @RequestParam(value = "reason", required = false) String reason) {
        ContractRelayDetailResponse response = contractRelayService.readContractRelayDetail(userId, contractRelayId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "연결 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "연결 목록 조회")
    @GetMapping
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Page<ContractRelayResponse>> getAllContractRelays(
            @AuthUser Long userId,
            Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<ContractRelayResponse> relays = contractRelayService.readAllContractRelays(userId, pageable, reason);
        return ResponseEntity.ok(relays);
    }

    @Operation(summary = "환자의 계약처 연결 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getContractRelaysByPatientNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ContractRelayResponse> relays = contractRelayService.readContractRelaysByPatientNo(userId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "연결 조회 성공",
                "data", relays
        ));
    }

    @Operation(summary = "환자의 사용 중인 계약처 연결 조회")
    @GetMapping("/patient/{patientNo}/active")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getActiveContractRelaysByPatientNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ContractRelayResponse> relays = contractRelayService.readActiveContractRelaysByPatientNo(userId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "활성화된 연결 조회 성공",
                "data", relays
        ));
    }

    @Operation(summary = "계약처에 연결된 환자 조회")
    @GetMapping("/contract/{contractCode}")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Page<ContractRelayResponse>> getContractRelaysByContractCode(
            @AuthUser Long userId,
            @PathVariable Long contractCode,
            Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<ContractRelayResponse> relays = contractRelayService.readContractRelaysByContractCode(userId, contractCode, pageable, reason);
        return ResponseEntity.ok(relays);
    }

    @Operation(summary = "연결 수정")
    @PutMapping("/{contractRelayId}")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> updateContractRelay(
            @PathVariable Long contractRelayId,
            @Valid @RequestBody ContractRelayUpdateRequest request) {
        ContractRelayResponse response = contractRelayService.updateContractRelay(contractRelayId, request);
        return ResponseEntity.ok(Map.of(
                "message", "연결 수정 성공",
                "data", response
        ));
    }

    @Operation(summary = "연결 삭제")
    @DeleteMapping("/{contractRelayId}")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteContractRelay(@PathVariable Long contractRelayId) {
        contractRelayService.deleteContractRelay(contractRelayId);
        return ResponseEntity.ok(Map.of(
                "message", "연결 삭제 성공"
        ));
    }

    @Operation(summary = "연결 사용 시작")
    @PostMapping("/{contractRelayId}/activate")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> activateContractRelay(@PathVariable Long contractRelayId) {
        contractRelayService.activateContractRelay(contractRelayId);
        return ResponseEntity.ok(Map.of(
                "message", "연결 활성화 성공"
        ));
    }

    @Operation(summary = "연결 사용 중지")
    @PostMapping("/{contractRelayId}/deactivate")
    @AuthRole({"STAFF", "ADMIN"})
    public ResponseEntity<Map<String, Object>> deactivateContractRelay(@PathVariable Long contractRelayId) {
        contractRelayService.deactivateContractRelay(contractRelayId);
        return ResponseEntity.ok(Map.of(
                "message", "연결 비활성화 성공"
        ));
    }
}