package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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

@Tag(name = "업무 권한")
@RestController
@RequestMapping("/api/finance-permissions")
@RequiredArgsConstructor
public class FinancePermissionController {

    private final FinancePermissionService permissionService;
    private final PermissionMenuService menuService;

    @Operation(summary = "내 업무 권한 조회")
    @GetMapping("/mine")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<List<FinancePermission>> mine(@AuthUser Long userId) {
        return ResponseEntity.ok(permissionService.mine(userId));
    }

    @Operation(summary = "직원별 업무 권한과 부여 이력 조회",
            description = "직군과 관계없이 PERMISSION_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<FinancePermissionBoard> board(@AuthUser Long userId) {
        return ResponseEntity.ok(permissionService.board(userId));
    }

    @Operation(summary = "직원에게 추가할 수 있는 메뉴와 현재 권한 조회",
            description = "직군과 관계없이 PERMISSION_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/menus")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<PermissionMenuBoard> menus(@AuthUser Long userId) {
        return ResponseEntity.ok(menuService.board(userId));
    }

    @Operation(summary = "직원의 메뉴 권한 변경",
            description = "화면에서 확인한 권한을 before 로 바꿀 권한을 after 로 보낸다. 그사이 권한이 바뀌었으면 409 로 거절한다. 여러 메뉴가 함께 쓰는 권한이 사라지면 affectedMenus 가 필수다. 빠지면 400 이고 실제와 다르면 409 이며 권한은 바뀌지 않는다. 직군과 관계없이 PERMISSION_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PutMapping("/menus/{menu}/users/{targetUserId}")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> changeMenu(@AuthUser Long userId, @PathVariable("menu") String menu,
                                           @PathVariable("targetUserId") Long targetUserId,
                                           @Valid @RequestBody MenuRequest request) {
        menuService.change(userId, targetUserId, PermissionMenu.of(menu), request.before(), request.after(),
                request.kept(), request.affectedMenus(), request.reason());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "업무 권한 부여",
            description = "직군과 관계없이 PERMISSION_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> grant(@AuthUser Long userId, @Valid @RequestBody GrantRequest request) {
        permissionService.grant(userId, request.userId(), request.permission(), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @Operation(summary = "업무 권한 회수",
            description = "여러 메뉴가 함께 쓰는 권한은 영향받는 메뉴를 affectedMenus 로 보내야 한다. 빠지면 400 이고 실제와 다르면 409 이며 권한은 바뀌지 않는다. 영향받는 메뉴가 없으면 빈 목록을 보낸다. 직군과 관계없이 PERMISSION_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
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
