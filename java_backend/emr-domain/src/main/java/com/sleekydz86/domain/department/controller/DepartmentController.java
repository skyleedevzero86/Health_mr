package com.sleekydz86.domain.department.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.domain.department.dto.DepartmentResponse;
import com.sleekydz86.domain.department.dto.OrgChartResponse;
import com.sleekydz86.domain.department.service.DepartmentService;
import com.sleekydz86.domain.department.service.OrgChartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.HttpStatus;
import jakarta.validation.Valid;
import com.sleekydz86.domain.department.dto.DepartmentCreateRequest;
import com.sleekydz86.domain.department.dto.DepartmentUpdateRequest;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "부서")
@RestController
@RequestMapping("/api/departments")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentService departmentService;
    private final OrgChartService orgChartService;

    @Operation(summary = "부서 목록 조회")
    @GetMapping
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<DepartmentResponse>> getDepartments() {
        return ResponseEntity.ok(departmentService.getAllDepartmentsOrdered().stream()
                .map(DepartmentResponse::from)
                .toList());
    }

    @Operation(summary = "부서 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<DepartmentResponse> createDepartment(@Valid @RequestBody DepartmentCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(DepartmentResponse.from(departmentService.createDepartment(request)));
    }

    @Operation(summary = "부서 수정")
    @PutMapping("/{departmentId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<DepartmentResponse> updateDepartment(@PathVariable Long departmentId,
                                                               @Valid @RequestBody DepartmentUpdateRequest request) {
        return ResponseEntity.ok(DepartmentResponse.from(departmentService.updateDepartment(departmentId, request)));
    }

    @Operation(summary = "조직도 조회")
    @GetMapping("/org-chart")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<OrgChartResponse> getOrgChart() {
        return ResponseEntity.ok(orgChartService.getOrgChart());
    }
}
