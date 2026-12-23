package com.sleekydz86.domain.notification.dto;

import com.sleekydz86.domain.notification.entity.UnhandledNotificationEntity;
import com.sleekydz86.domain.notification.type.UnhandledReason;

import java.time.LocalDateTime;

public record UnhandledNotificationResponse(Long id, String institutionCode, String institutionName, String reasonLabel,
                                            String title, String refType, String refId, LocalDateTime createdAt) {

    public static UnhandledNotificationResponse of(UnhandledNotificationEntity entity, String institutionName) {
        return new UnhandledNotificationResponse(entity.getId(), entity.getInttCd(), institutionName,
                UnhandledReason.valueOf(entity.getReason()).getLabel(), entity.getTitle(),
                entity.getRefType(), entity.getRefId(), entity.getCreatedAt());
    }
}
