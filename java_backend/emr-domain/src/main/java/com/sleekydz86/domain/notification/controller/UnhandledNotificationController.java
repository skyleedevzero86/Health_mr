package com.sleekydz86.domain.notification.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.notification.dto.UnhandledNotificationResponse;
import com.sleekydz86.domain.notification.service.UnhandledNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/unhandled-notifications")
@RequiredArgsConstructor
public class UnhandledNotificationController {

    private final UnhandledNotificationService service;

    @GetMapping
    @AuthRole({"ADMIN"})
    public List<UnhandledNotificationResponse> findOpen() {
        return service.findOpen();
    }

    @PostMapping("/{id}/resolve")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Void> resolve(@AuthUser Long actorId, @PathVariable Long id) {
        service.resolve(actorId, id);
        return ResponseEntity.noContent().build();
    }
}
