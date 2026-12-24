package com.sleekydz86.finance.operation;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영 현황")
@RestController
@RequestMapping("/api/operations/status")
@RequiredArgsConstructor
public class OperationStatusController {

    private final OperationStatusService statusService;

    @Operation(summary = "병원 운영 현황 조회",
            description = "원무도 OPERATION_STATUS_VIEW 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<OperationStatusService.OperationStatus> status(@AuthUser Long userId) {
        return ResponseEntity.ok(statusService.status(userId));
    }
}
