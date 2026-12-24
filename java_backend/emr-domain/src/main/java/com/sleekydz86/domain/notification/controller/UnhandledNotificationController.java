package com.sleekydz86.domain.notification.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.notification.dto.UnhandledNotificationResponse;
import com.sleekydz86.domain.notification.service.UnhandledNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "미처리 알림")
@RestController
@RequestMapping("/api/admin/unhandled-notifications")
@RequiredArgsConstructor
public class UnhandledNotificationController {

    private final UnhandledNotificationService service;

    @Operation(summary = "미처리 알림 목록 조회")
    @GetMapping
    @AuthRole({"ADMIN"})
    public List<UnhandledNotificationResponse> findOpen() {
        return service.findOpen();
    }

    @Operation(summary = "미처리 알림 처리 완료")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PostMapping("/{id}/resolve")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Void> resolve(@AuthUser Long actorId, @PathVariable Long id) {
        service.resolve(actorId, id);
        return ResponseEntity.noContent().build();
    }
}
