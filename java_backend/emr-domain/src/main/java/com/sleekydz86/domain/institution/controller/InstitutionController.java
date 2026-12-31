package com.sleekydz86.domain.institution.controller;

import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.domain.institution.dto.InstitutionCreateRequest;
import com.sleekydz86.domain.institution.dto.InstitutionResponse;
import com.sleekydz86.domain.institution.dto.InstitutionUpdateRequest;
import com.sleekydz86.domain.institution.service.InstitutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Tag(name = "병원")
@RestController
@RequestMapping("/api/institutions")
@RequiredArgsConstructor
public class InstitutionController {

    private final InstitutionService institutionService;

    @Operation(summary = "병원 등록")
    @PostMapping
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<InstitutionResponse> create(@AuthUser Long actorId, @RequestBody InstitutionCreateRequest request) {
        InstitutionResponse response = institutionService.create(actorId, request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "병원 코드로 조회")
    @GetMapping("/code/{institutionCode}")
    @AuthRole
    public ResponseEntity<InstitutionResponse> findByCode(@PathVariable String institutionCode) {
        InstitutionResponse response = institutionService.findByCode(institutionCode);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "병원 상세 조회")
    @GetMapping("/{institutionId}")
    @AuthRole
    public ResponseEntity<InstitutionResponse> findById(@PathVariable Long institutionId) {
        InstitutionResponse response = institutionService.findById(institutionId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "병원 목록 조회")
    @GetMapping
    @AuthRole
    public ResponseEntity<List<InstitutionResponse>> findAll() {
        List<InstitutionResponse> responses = institutionService.findAllActive();
        return ResponseEntity.ok(responses);
    }

    @Operation(summary = "사용 중지한 병원까지 모두 조회")
    @GetMapping("/all")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<InstitutionResponse>> findAllForAdmin() {
        List<InstitutionResponse> responses = institutionService.findAll();
        return ResponseEntity.ok(responses);
    }

    @Operation(summary = "병원 정보 수정")
    @PutMapping("/{institutionId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<InstitutionResponse> update(
            @AuthUser Long actorId,
            @PathVariable Long institutionId,
            @RequestBody InstitutionUpdateRequest request
    ) {
        InstitutionResponse response = institutionService.update(actorId, institutionId, request);
        return ResponseEntity.ok(response);
    }


    @Operation(summary = "병원 사용 시작")
    @PostMapping("/{institutionId}/activate")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<InstitutionResponse> activate(@AuthUser Long actorId, @PathVariable Long institutionId) {
        InstitutionResponse response = institutionService.activate(actorId, institutionId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "병원 사용 중지",
            description = "중지하면 그 병원 직원은 로그인할 수 없고 쓰던 토큰도 막힌다")
    @PostMapping("/{institutionId}/deactivate")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<InstitutionResponse> deactivate(@AuthUser Long actorId, @PathVariable Long institutionId) {
        InstitutionResponse response = institutionService.deactivate(actorId, institutionId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "병원 삭제")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @DeleteMapping("/{institutionId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> delete(@AuthUser Long actorId, @PathVariable Long institutionId) {
        institutionService.delete(actorId, institutionId);
        return ResponseEntity.noContent().build();
    }
}

