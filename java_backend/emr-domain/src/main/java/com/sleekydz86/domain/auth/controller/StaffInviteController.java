package com.sleekydz86.domain.auth.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.auth.dto.StaffInviteCancelRequest;
import com.sleekydz86.domain.auth.dto.StaffInviteItem;
import com.sleekydz86.domain.auth.dto.StaffInviteResponse;
import com.sleekydz86.domain.auth.service.StaffInviteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "직원 가입 초대")
@RestController
@RequestMapping("/api/staff-invites")
@RequiredArgsConstructor
public class StaffInviteController {

    private final StaffInviteService staffInviteService;

    @Operation(summary = "직원 가입 초대코드 발급",
            description = "직원 관리 권한이 있어야 한다. 지금 병원에만 가입할 수 있는 코드이며 그 병원이 쓰는 부서만 보인다. "
                    + "사흘 동안 한 사람만 쓸 수 있고 코드는 이 응답에서만 볼 수 있다")
    @ApiResponse(responseCode = "201", description = "발급됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<StaffInviteResponse> issue(@AuthUser Long actorId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(staffInviteService.issue(actorId));
    }

    @Operation(summary = "초대코드 목록", description = "직원 관리 권한이 있어야 한다. 지금 병원에서 최근 30일 동안 발급한 코드의 상태만 보이고 코드 원문은 보이지 않는다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<List<StaffInviteItem>> list(@AuthUser Long actorId) {
        return ResponseEntity.ok(staffInviteService.list(actorId));
    }

    @Operation(summary = "초대코드 취소",
            description = "직원 관리 권한이 있어야 한다. 지금 병원에서 발급한 코드만 취소한다. 취소하면 바로 가입할 수 없다. 이미 가입한 직원은 그대로 둔다")
    @PostMapping("/{inviteId}/cancel")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> cancel(@AuthUser Long actorId, @PathVariable String inviteId, @Valid @RequestBody StaffInviteCancelRequest request) {
        staffInviteService.cancel(actorId, inviteId, request.reason());
        return ResponseEntity.ok().build();
    }
}
