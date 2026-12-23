package com.sleekydz86.finance.operation;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/operations/status")
@RequiredArgsConstructor
public class OperationStatusController {

    private final OperationStatusService statusService;

    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<OperationStatusService.OperationStatus> status(@AuthUser Long userId) {
        return ResponseEntity.ok(statusService.status(userId));
    }
}
