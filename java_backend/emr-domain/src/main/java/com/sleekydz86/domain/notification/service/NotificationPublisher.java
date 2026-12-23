package com.sleekydz86.domain.notification.service;

import com.sleekydz86.domain.notification.type.UnhandledReason;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Supplier;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPublisher {

    private final NotificationService notificationService;
    private final UnhandledNotificationService unhandledNotifications;

    public void publish(NotificationDraft draft) {
        afterCommit(() -> deliver(draft));
    }

    public void publishOrRecord(UnhandledNotice notice, Supplier<NotificationDraft> resolver) {
        afterCommit(() -> {
            UnhandledReason reason = UnhandledReason.NO_RECIPIENT;
            try {
                if (notificationService.deliver(resolver)) {
                    closeDelivered(notice);
                    return;
                }
            } catch (Exception e) {
                log.warn("업무 알림 생성 실패 기준={} {}", notice.refType(), notice.refId(), e);
                reason = UnhandledReason.SEND_FAILED;
            }
            record(notice, reason);
        });
    }

    public void closeUnhandled(String inttCd, String refType, String refId) {
        afterCommit(() -> {
            try {
                unhandledNotifications.closeByRef(inttCd, refType, refId);
            } catch (Exception e) {
                log.warn("미처리 알림 정리 실패 기준={} {}", refType, refId, e);
            }
        });
    }

    private void closeDelivered(UnhandledNotice notice) {
        try {
            unhandledNotifications.closeDelivered(notice);
        } catch (Exception e) {
            log.warn("미처리 알림 정리 실패 기준={} {}", notice.refType(), notice.refId(), e);
        }
    }

    private void record(UnhandledNotice notice, UnhandledReason reason) {
        try {
            unhandledNotifications.record(notice, reason);
        } catch (Exception e) {
            log.error("미처리 알림 기록 실패 기준={} {}", notice.refType(), notice.refId(), e);
        }
    }

    private void afterCommit(Runnable work) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    work.run();
                }
            });
            return;
        }
        work.run();
    }

    private void deliver(NotificationDraft draft) {
        try {
            notificationService.createForRecipients(draft);
        } catch (Exception e) {
            log.warn("업무 알림 생성 실패 종류={} 기준={}", draft.type(), draft.refId(), e);
        }
    }
}
