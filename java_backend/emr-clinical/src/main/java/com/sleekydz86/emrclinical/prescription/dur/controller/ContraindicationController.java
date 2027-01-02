package com.sleekydz86.emrclinical.prescription.dur.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.prescription.dto.ContraindicationCheckResult;
import com.sleekydz86.emrclinical.prescription.dur.dto.ContraindicationPage;
import com.sleekydz86.emrclinical.prescription.dur.service.ContraindicationQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "의약품 안전 자료")
@RestController
@RequestMapping("/api/prescription/dur/contraindications")
@RequiredArgsConstructor
public class ContraindicationController {

    private final ContraindicationQueryService queryService;

    @Operation(summary = "병용금기 자료 찾기", description = "의사와 간호사와 약사가 약 이름 일부나 제품 코드로 찾는다. 짝의 앞뒤 어느 쪽에 있어도 나온다. "
            + "자료를 아직 들여놓지 않았으면 dataLoaded 가 false 이며 금기가 없다는 뜻이 아니다.")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST"})
    public ResponseEntity<ContraindicationPage> search(
            @Parameter(description = "약 이름 일부나 제품 코드. 2자에서 100자까지") @RequestParam String keyword,
            @Parameter(description = "쪽 번호. 0부터 센다") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "한 쪽의 건수. 100까지") @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(queryService.search(keyword, page, size));
    }

    @Operation(summary = "고른 약끼리 병용금기인지 확인", description = "의사와 간호사와 약사가 품목 기준 코드 2개에서 20개를 골라 확인한다. "
            + "확인할 수 없었던 약은 unverifiedDrugCodes 에 따로 주고 안전하다고 답하지 않는다. 처방을 막지는 않는다.")
    @GetMapping("/check")
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST"})
    public ResponseEntity<ContraindicationCheckResult> check(
            @Parameter(description = "품목 기준 코드. 여러 번 적는다") @RequestParam List<String> itemSeq) {
        return ResponseEntity.ok(queryService.check(itemSeq));
    }
}
