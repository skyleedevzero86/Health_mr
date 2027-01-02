package com.sleekydz86.emrclinical.prescription.api.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionResponse;
import com.sleekydz86.emrclinical.prescription.service.DrugAdministrativeActionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "의약품 행정 처분")
@RestController
@RequestMapping("/api/prescription/drug-admin-action")
@RequiredArgsConstructor
public class DrugAdministrativeActionController {
    
    private final DrugAdministrativeActionService adminActionService;
    
    @Operation(summary = "의약품의 행정 처분 조회", description = "원무와 의사와 약사가 품목 기준 코드로 본다. 바깥 서비스가 답하지 않으면 처분이 없다고 답하지 않고 503 으로 알린다. 처분 자료가 없으면 200 으로 빈 자료를 준다.")
    @GetMapping("/item/{itemSeq}")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR", "PHARMACIST"})
    public ResponseEntity<Map<String, Object>> getActionsByItemSeq(
            @PathVariable String itemSeq) {
        AdministrativeActionResponse response = adminActionService.findAdministrativeAction(itemSeq);
        
        return ResponseEntity.ok(Map.of(
                "message", "행정처분 정보 조회 성공",
                "itemSeq", itemSeq,
                "data", response != null ? response : Map.of()
        ));
    }
    
    @Operation(summary = "현재 행정 처분 중인지 확인", description = "원무와 의사와 약사가 품목 기준 코드로 본다. 바깥 서비스가 답하지 않으면 처분이 없다고 답하지 않고 503 으로 알린다. "
            + "status 가 CHECKED 이면 hasActiveAction 으로 처분이 있고 없음을 확인한 것이고 UNAVAILABLE 이면 종료일을 읽을 수 없거나 받지 못한 처분이 있어 없다고 볼 수 없다.")
    @GetMapping("/item/{itemSeq}/check")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR", "PHARMACIST"})
    public ResponseEntity<Map<String, Object>> checkActiveAction(
            @PathVariable String itemSeq) {
        AdministrativeActionResponse response = adminActionService.findAdministrativeAction(itemSeq);
        boolean hasActive = adminActionService.hasActiveAction(response);
        boolean unread = adminActionService.hasUnreadAction(response);
        
        return ResponseEntity.ok(Map.of(
                "itemSeq", itemSeq,
                "hasActiveAction", hasActive,
                "status", unread ? "UNAVAILABLE" : "CHECKED",
                "message", hasActive ? "유효한 행정처분이 있습니다"
                        : unread ? "행정처분 내역 가운데 확인하지 못한 것이 있어 처분이 없다고 볼 수 없습니다" : "유효한 행정처분이 없습니다"
        ));
    }
}

