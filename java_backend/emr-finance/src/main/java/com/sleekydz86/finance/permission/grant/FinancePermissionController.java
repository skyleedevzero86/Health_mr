package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/finance-permissions")
@RequiredArgsConstructor
public class FinancePermissionController {

    private final FinancePermissionService permissionService;

    @GetMapping("/mine")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<List<FinancePermission>> mine(@AuthUser Long userId) {
        return ResponseEntity.ok(permissionService.mine(userId));
    }

    @GetMapping
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<FinancePermissionBoard> board(@AuthUser Long userId) {
        return ResponseEntity.ok(permissionService.board(userId));
    }

    @PostMapping
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> grant(@AuthUser Long userId, @Valid @RequestBody GrantRequest request) {
        permissionService.grant(userId, request.userId(), request.permission(), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/{grantId}/revoke")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> revoke(@AuthUser Long userId, @PathVariable("grantId") Long grantId,
                                       @Valid @RequestBody RevokeRequest request) {
        permissionService.revoke(userId, grantId, request.reason());
        return ResponseEntity.noContent().build();
    }

    public record GrantRequest(@NotNull Long userId, @NotNull FinancePermission permission,
                               @NotBlank @Size(max = 200) String reason) {
    }

    public record RevokeRequest(@NotBlank @Size(max = 200) String reason) {
    }
}
