package com.sleekydz86.emrclinical.checkin.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.checkin.dto.ReassignAccessResponse;
import com.sleekydz86.emrclinical.checkin.service.ReassignAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ReassignAccessController {

    private final ReassignAccessService reassignAccessService;

    @GetMapping("/api/check-in-reassign-access")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<ReassignAccessResponse>> getAdminAccess() {
        return ResponseEntity.ok(reassignAccessService.findAdmins());
    }
}
