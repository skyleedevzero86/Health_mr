package com.sleekydz86.emrclinical.prescription.dur.controller;

import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportResult;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/prescription/dur")
@RequiredArgsConstructor
public class DurImportController {

    private final DurImportService durImportService;

    @PostMapping("/import")
    @AuthRole({"ADMIN"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<DurImportResult> importDurFiles() {
        return ResponseEntity.ok(durImportService.importAll());
    }
}
