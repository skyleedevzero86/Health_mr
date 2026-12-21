package com.sleekydz86.domain.notification.service;

import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;

import java.util.Collection;
import java.util.Set;

public record NotificationDraft(String inttCd, Set<RoleType> roles, Collection<Long> extraUserIds,
                                NotificationType type, String title, String body,
                                String refType, String refId, String dedupeKey) {
}
