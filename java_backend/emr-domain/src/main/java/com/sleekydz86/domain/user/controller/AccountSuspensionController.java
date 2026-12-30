package com.sleekydz86.domain.user.controller;

import com.sleekydz86.domain.user.dto.AccountSuspensionRequest;
import com.sleekydz86.domain.user.dto.AccountSuspensionResponse;
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "직원")
@RestController
@RequestMapping("/api/account-suspensions")
@RequiredArgsConstructor
public class AccountSuspensionController {

    private static final int MAX_SIZE = 100;

    private final AccountSuspensionService suspensionService;

    @Operation(summary = "직원 정지 기록 조회",
            description = "지금 고른 병원의 정지 사유와 정지한 날과 처리한 사람을 최근 것부터 돌려준다. "
                    + "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Page<AccountSuspensionResponse>> list(
            @AuthUser Long actorId,
            @RequestParam(defaultValue = "true") boolean activeOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_SIZE));
        return ResponseEntity.ok(suspensionService.list(actorId, activeOnly, pageable));
    }

    @Operation(summary = "정지 사유 고치기",
            description = "정지 중인 기록만 고칠 수 있다. 타 병원 이직으로 바꾸면 이 병원에서 받은 업무 권한을 회수한다. "
                    + "본인이 탈퇴한 기록은 타 병원 이직으로만 바꿀 수 있고 타 병원 이직은 시스템 관리자만 다른 사유로 바꾼다. "
                    + "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/{suspensionId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> explain(@AuthUser Long actorId, @PathVariable Long suspensionId,
                                        @Valid @RequestBody AccountSuspensionRequest request) {
        suspensionService.explain(actorId, suspensionId, request.reason(), request.note());
        return ResponseEntity.ok().build();
    }
}
