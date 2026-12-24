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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/finance-permissions")
@RequiredArgsConstructor
public class FinancePermissionController {

    private final FinancePermissionService permissionService;
    private final PermissionMenuService menuService;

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

    @GetMapping("/menus")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<PermissionMenuBoard> menus(@AuthUser Long userId) {
        return ResponseEntity.ok(menuService.board(userId));
    }

    @PutMapping("/menus/{menu}/users/{targetUserId}")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> changeMenu(@AuthUser Long userId, @PathVariable("menu") String menu,
                                           @PathVariable("targetUserId") Long targetUserId,
                                           @Valid @RequestBody MenuRequest request) {
        menuService.change(userId, targetUserId, PermissionMenu.of(menu), request.before(), request.after(),
                request.kept(), request.affectedMenus(), request.reason());
        return ResponseEntity.noContent().build();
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
        permissionService.revoke(userId, grantId, request.affectedMenus(), request.reason());
        return ResponseEntity.noContent().build();
    }

    public record GrantRequest(@NotNull Long userId, @NotNull FinancePermission permission,
                               @NotBlank @Size(max = 200) String reason) {
    }

    public record MenuRequest(@NotNull Set<@NotNull FinancePermission> before,
                              @NotNull Set<@NotNull FinancePermission> after,
                              Set<@NotNull FinancePermission> kept,
                              Set<@NotNull PermissionMenu> affectedMenus,
                              @NotBlank @Size(max = 200) String reason) {
    }

    public record RevokeRequest(Set<@NotNull PermissionMenu> affectedMenus, @NotBlank @Size(max = 200) String reason) {
    }
}
