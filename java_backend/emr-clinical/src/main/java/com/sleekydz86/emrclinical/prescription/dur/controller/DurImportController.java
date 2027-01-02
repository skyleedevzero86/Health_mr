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

    @Operation(summary = "함께 먹으면 안 되는 약 자료 가져오기",
            description = "새 파일을 모두 확인한 뒤에만 지금 자료를 바꾼다. 파일이 깨졌거나 꼭 있어야 할 값이 비었거나 지금 자료의 90% 이상이 남지 않으면 바꾸지 않고 까닭을 400 으로 답한다. "
                    + "90% 는 dur.import.minimum-ratio 로 바꿀 수 있다. 바꾸는 도중에 실패하면 지금 자료가 그대로 남는다")
    @PostMapping("/import")
    @AuthRole({"ADMIN"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<DurImportResult> importDurFiles() {
        return ResponseEntity.ok(durImportService.importAll());
    }
}
