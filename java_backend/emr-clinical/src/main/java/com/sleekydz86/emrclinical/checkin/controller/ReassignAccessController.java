package com.sleekydz86.emrclinical.checkin.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.checkin.dto.ReassignAccessResponse;
import com.sleekydz86.emrclinical.checkin.service.ReassignAccessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "배정 변경 권한")
@RestController
@RequiredArgsConstructor
public class ReassignAccessController {

    private final ReassignAccessService reassignAccessService;

    @Operation(summary = "담당의를 다시 배정할 수 있는 직원 조회")
    @GetMapping("/api/check-in-reassign-access")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<ReassignAccessResponse>> getAdminAccess() {
        return ResponseEntity.ok(reassignAccessService.findAdmins());
    }
}
