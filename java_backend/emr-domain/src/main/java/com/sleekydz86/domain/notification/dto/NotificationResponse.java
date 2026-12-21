package com.sleekydz86.domain.notification.dto;

import com.sleekydz86.domain.notification.entity.NotificationEntity;
import com.sleekydz86.domain.notification.type.NotificationType;

import java.time.LocalDateTime;

public record NotificationResponse(Long id, String type, String typeLabel, String title, String body,
                                   String refType, String refId, LocalDateTime createdAt, boolean read) {

    public static NotificationResponse from(NotificationEntity e) {
        String label;
        try {
            label = NotificationType.valueOf(e.getNotificationType()).getLabel();
        } catch (IllegalArgumentException ex) {
            label = e.getNotificationType();
        }
        return new NotificationResponse(e.getId(), e.getNotificationType(), label, e.getTitle(), e.getBody(),
                e.getRefType(), e.getRefId(), e.getCreatedAt(), e.getReadAt() != null);
    }
}
