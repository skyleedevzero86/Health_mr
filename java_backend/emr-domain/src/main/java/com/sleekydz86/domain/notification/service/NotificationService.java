package com.sleekydz86.domain.notification.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.dto.NotificationResponse;
import com.sleekydz86.domain.notification.repository.NotificationRepository;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class NotificationService {

    public static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TITLE = 200;
    private static final int MAX_BODY = 500;

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<NotificationResponse> list(Long userId, String type, boolean unreadOnly, int page, int size) {
        String institution = TenantContext.requireTenantId();
        String typeName = null;
        if (type != null && !type.isBlank()) {
            try {
                typeName = NotificationType.valueOf(type).name();
            } catch (IllegalArgumentException e) {
                throw new ValidationException("알 수 없는 알림 종류입니다.");
            }
        }
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        return notificationRepository.search(userId, institution, typeName, unreadOnly, PageRequest.of(Math.max(page, 0), safeSize))
                .map(NotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return notificationRepository.countUnread(userId, TenantContext.requireTenantId());
    }

    @Transactional
    public void markRead(Long userId, Long notificationId) {
        String institution = TenantContext.requireTenantId();
        int updated = notificationRepository.markRead(notificationId, userId, institution, LocalDateTime.now());
        if (updated == 0 && !notificationRepository.existsOwned(notificationId, userId, institution)) {
            throw new NotFoundException("알림을 찾을 수 없습니다.");
        }
    }

    @Transactional
    public int markAllRead(Long userId) {
        return notificationRepository.markAllRead(userId, TenantContext.requireTenantId(), LocalDateTime.now());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int createForRecipients(NotificationDraft draft) {
        return insert(draft, recipientsOf(draft));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean deliver(Supplier<NotificationDraft> resolver) {
        NotificationDraft draft = resolver.get();
        Set<Long> recipients = draft == null ? Set.of() : recipientsOf(draft);
        if (recipients.isEmpty()) {
            return false;
        }
        insert(draft, recipients);
        return true;
    }

    private Set<Long> recipientsOf(NotificationDraft draft) {
        Set<Long> recipients = new LinkedHashSet<>();
        if (draft.roles() != null && !draft.roles().isEmpty()) {
            for (UserEntity user : userRepository.findActiveByInstitution(draft.inttCd())) {
                if (draft.roles().contains(user.getRole())) {
                    recipients.add(user.getId());
                }
            }
        }
        if (draft.extraUserIds() != null) {
            for (Long id : draft.extraUserIds()) {
                if (id != null && userRepository.findActiveByInstitution(draft.inttCd()).stream().anyMatch(u -> id.equals(u.getId()))) {
                    recipients.add(id);
                }
            }
        }
        return recipients;
    }

    private int insert(NotificationDraft draft, Set<Long> recipients) {
        int created = 0;
        LocalDateTime now = LocalDateTime.now();
        for (Long recipient : recipients) {
            created += notificationRepository.insertIgnore(draft.inttCd(), recipient, draft.type().name(),
                    cut(draft.title(), MAX_TITLE), cut(draft.body(), MAX_BODY), draft.refType(), draft.refId(),
                    cut(draft.dedupeKey(), 100), now);
        }
        return created;
    }

    private static String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
