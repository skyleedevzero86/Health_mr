package com.sleekydz86.care.consent.controller;

import com.sleekydz86.care.consent.dto.TemplateRequest;
import com.sleekydz86.care.consent.dto.TemplateResponse;
import com.sleekydz86.care.consent.service.ConsentTemplateService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "동의서 양식")
@RestController
@RequestMapping("/api/consent-templates")
@RequiredArgsConstructor
public class ConsentTemplateController {

    private final ConsentTemplateService templateService;

    @Operation(summary = "동의서 양식 만들기")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"ADMIN"})
    public ResponseEntity<TemplateResponse> create(@AuthUser Long userId, @RequestBody TemplateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.create(userId, request));
    }

    @Operation(summary = "기본 동의서 양식 가져오기")
    @PostMapping("/defaults")
    @AuthRole({"ADMIN"})
    public ResponseEntity<List<String>> importDefaults(@AuthUser Long userId) {
        return ResponseEntity.ok(templateService.importDefaults(userId));
    }

    @Operation(summary = "동의서 양식 수정")
    @PutMapping("/{templateId}")
    @AuthRole({"ADMIN"})
    public ResponseEntity<TemplateResponse> update(@AuthUser Long userId, @PathVariable("templateId") Long templateId,
                                                   @RequestBody TemplateRequest request) {
        return ResponseEntity.ok(templateService.update(userId, templateId, request));
    }

    @Operation(summary = "동의서 양식 게시")
    @PostMapping("/{templateId}/publish")
    @AuthRole({"ADMIN"})
    public ResponseEntity<TemplateResponse> publish(@AuthUser Long userId, @PathVariable("templateId") Long templateId) {
        return ResponseEntity.ok(templateService.publish(userId, templateId));
    }

    @Operation(summary = "동의서 양식 사용 종료")
    @PostMapping("/{templateId}/retire")
    @AuthRole({"ADMIN"})
    public ResponseEntity<TemplateResponse> retire(@AuthUser Long userId, @PathVariable("templateId") Long templateId) {
        return ResponseEntity.ok(templateService.retire(userId, templateId));
    }

    @Operation(summary = "동의서 양식의 새 판 만들기")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/{templateId}/revisions")
    @AuthRole({"ADMIN"})
    public ResponseEntity<TemplateResponse> revise(@AuthUser Long userId, @PathVariable("templateId") Long templateId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.revise(userId, templateId));
    }

    @Operation(summary = "동의서 양식 목록 조회")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<List<TemplateResponse>> list(@RequestParam(value = "code", required = false) String code) {
        return ResponseEntity.ok(templateService.list(code));
    }

    @Operation(summary = "동의서 양식 상세 조회")
    @GetMapping("/{templateId}")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<TemplateResponse> get(@PathVariable("templateId") Long templateId) {
        return ResponseEntity.ok(templateService.get(templateId));
    }
}
