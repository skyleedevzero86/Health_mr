package com.sleekydz86.domain.notification.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPublisher {

    private final NotificationService notificationService;

    public void publish(NotificationDraft draft) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliver(draft);
                }
            });
            return;
        }
        deliver(draft);
    }

    private void deliver(NotificationDraft draft) {
        try {
            notificationService.createForRecipients(draft);
        } catch (Exception e) {
            log.warn("업무 알림 생성 실패 종류={} 기준={}", draft.type(), draft.refId(), e);
        }
    }
}
