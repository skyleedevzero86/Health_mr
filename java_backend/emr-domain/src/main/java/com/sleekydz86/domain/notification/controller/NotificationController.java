package com.sleekydz86.domain.notification.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.notification.dto.NotificationResponse;
import com.sleekydz86.domain.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Page<NotificationResponse> list(@AuthUser Long userId,
                                           @RequestParam(required = false) String type,
                                           @RequestParam(defaultValue = "false") boolean unreadOnly,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return notificationService.list(userId, type, unreadOnly, page, size);
    }

    @GetMapping("/unread-count")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Map<String, Long> unreadCount(@AuthUser Long userId) {
        return Map.of("count", notificationService.unreadCount(userId));
    }

    @PostMapping("/{notificationId}/read")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Map<String, Boolean> markRead(@AuthUser Long userId, @PathVariable Long notificationId) {
        notificationService.markRead(userId, notificationId);
        return Map.of("read", true);
    }

    @PostMapping("/read-all")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Map<String, Integer> markAllRead(@AuthUser Long userId) {
        return Map.of("updated", notificationService.markAllRead(userId));
    }
}
