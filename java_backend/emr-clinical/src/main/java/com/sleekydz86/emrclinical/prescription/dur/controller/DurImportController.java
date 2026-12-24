package com.sleekydz86.emrclinical.prescription.dur.controller;

import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportResult;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "의약품 안전 자료")
@RestController
@RequestMapping("/api/prescription/dur")
@RequiredArgsConstructor
public class DurImportController {

    private final DurImportService durImportService;

    @Operation(summary = "함께 먹으면 안 되는 약 자료 가져오기")
    @PostMapping("/import")
    @AuthRole({"ADMIN"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<DurImportResult> importDurFiles() {
        return ResponseEntity.ok(durImportService.importAll());
    }
}
