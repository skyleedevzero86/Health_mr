package com.sleekydz86.emrclinical.prescription.api.controller;

import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoItemResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoSearchRequest;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "의약품 정보")
@RestController
@RequestMapping("/api/prescription/drug-info")
@RequiredArgsConstructor
public class DrugInfoApiController {

    private static final String OUTSIDE_RULE = "바깥 의약품 정보 서비스가 답하지 않으면 결과가 없다고 답하지 않고 503 으로 알린다. 찾은 것이 없으면 200 으로 빈 자료를 준다.";

    private final DrugInfoService drugInfoService;

    @Operation(summary = "의약품 검색", description = OUTSIDE_RULE)
    @GetMapping("/search")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE", "PHARMACIST" })
    @AuditLog(action = AuditLog.ActionType.READ)
    public ResponseEntity<Map<String, Object>> searchDrugInfo(
            @RequestParam(required = false) String itemName,
            @RequestParam(required = false) String itemSeq,
            @RequestParam(required = false) String entpName,
            @RequestParam(defaultValue = "1") Integer pageNo,
            @RequestParam(defaultValue = "10") Integer numOfRows) {

        DrugInfoSearchRequest request = DrugInfoSearchRequest.builder()
                .itemName(itemName)
                .itemSeq(itemSeq)
                .entpName(entpName)
                .pageNo(pageNo)
                .numOfRows(numOfRows)
                .build();

        List<DrugInfoItemResponse> items = drugInfoService.searchDrugInfo(request);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "검색 성공");
        response.put("data", items);
        response.put("count", items.size());

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "품목 기준 코드로 의약품 조회", description = OUTSIDE_RULE)
    @GetMapping("/item-seq/{itemSeq}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE", "PHARMACIST" })
    @AuditLog(action = AuditLog.ActionType.READ)
    public ResponseEntity<Map<String, Object>> getDrugInfoByItemSeq(@PathVariable String itemSeq) {
        DrugInfoItemResponse drugInfo = drugInfoService.getDrugInfoByItemSeq(itemSeq);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "조회 성공");
        response.put("data", drugInfo);

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "제품 이름으로 의약품 검색", description = OUTSIDE_RULE)
    @GetMapping("/item-name/{itemName}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE", "PHARMACIST" })
    @AuditLog(action = AuditLog.ActionType.READ)
    public ResponseEntity<Map<String, Object>> searchDrugInfoByItemName(@PathVariable String itemName) {
        List<DrugInfoItemResponse> items = drugInfoService.searchDrugInfoByItemName(itemName);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "검색 성공");
        response.put("data", items);
        response.put("count", items.size());

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "약품 코드 확인", description = OUTSIDE_RULE)
    @GetMapping("/validate/{drugCode}")
    @AuthRole({ "DOCTOR", "ADMIN", "STAFF", "NURSE", "PHARMACIST" })
    public ResponseEntity<Map<String, Object>> validateDrugCode(@PathVariable String drugCode) {
        boolean isValid = drugInfoService.validateDrugCode(drugCode);

        Map<String, Object> response = new HashMap<>();
        response.put("drugCode", drugCode);
        response.put("isValid", isValid);
        response.put("message", isValid ? "유효한 약물 코드입니다." : "유효하지 않은 약물 코드입니다.");

        return ResponseEntity.ok(response);
    }

    @Operation(summary = "함께 먹으면 안 되는 약 확인", description = OUTSIDE_RULE)
    @PostMapping("/check-interactions")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE", "PHARMACIST" })
    @AuditLog(action = AuditLog.ActionType.READ)
    public ResponseEntity<Map<String, Object>> checkDrugInteractions(
            @Valid @RequestBody List<String> drugCodes) {
        List<String> interactionWarnings = drugInfoService.checkDrugInteractions(drugCodes);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "상호작용 검사 완료");
        response.put("drugCodes", drugCodes);
        response.put("interactionWarnings", interactionWarnings);
        response.put("hasInteractions", !interactionWarnings.isEmpty());

        return ResponseEntity.ok(response);
    }
}