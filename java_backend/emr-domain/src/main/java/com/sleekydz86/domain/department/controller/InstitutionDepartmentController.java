package com.sleekydz86.domain.department.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.department.dto.InstitutionDepartmentRequest;
import com.sleekydz86.domain.department.dto.InstitutionDepartmentResponse;
import com.sleekydz86.domain.department.service.InstitutionDepartmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "병원별 사용 부서")
@RestController
@RequestMapping("/api/institution-departments")
@RequiredArgsConstructor
public class InstitutionDepartmentController {

    private final InstitutionDepartmentService institutionDepartmentService;

    @Operation(summary = "우리 병원 사용 부서 조회", description = "직원 관리 권한이 있어야 한다. 전체 부서와 지금 병원이 쓰는지를 돌려준다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<List<InstitutionDepartmentResponse>> list(@AuthUser Long actorId) {
        return ResponseEntity.ok(institutionDepartmentService.list(actorId));
    }

    @Operation(summary = "우리 병원 사용 부서 변경",
            description = "직원 관리 권한이 있어야 한다. 쓰지 않게 바꾸면 새로 가입하는 직원이 고를 수 없다. 이미 있는 직원의 부서는 바뀌지 않는다")
    @PutMapping("/{departmentId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> change(@AuthUser Long actorId, @PathVariable Long departmentId,
                                       @Valid @RequestBody InstitutionDepartmentRequest request) {
        institutionDepartmentService.change(actorId, departmentId, request.active());
        return ResponseEntity.ok().build();
    }
}
