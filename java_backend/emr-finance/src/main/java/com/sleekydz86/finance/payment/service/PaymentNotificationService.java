package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.notification.service.NotificationService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentNotificationService {

    private static final int MAIL_WORKERS = 2;
    private static final int WAITING_MAILS = 200;
    private static final long DRAIN_SECONDS = 10;

    private final NotificationService notificationService;
    private final ThreadPoolExecutor mailWorkers = mailWorkers();

    public void sendPaymentCompletedNotification(PaymentEntity payment) {
        try {
            PatientEntity patient = payment.getPatientEntity();
            if (patient == null) {
                log.warn("환자 정보가 없어 알림을 발송할 수 없습니다. PaymentId={}", payment.getPaymentId());
                return;
            }

            String patientEmail = UnreadableValue.orNull(patient.getPatientEmailValue());
            if (patientEmail != null && !patientEmail.isEmpty()) {
                String subject = "결제 완료 안내";
                String message = String.format(
                        "안녕하세요 %s님,\n\n" +
                                "결제가 완료되었습니다.\n\n" +
                                "결제 정보:\n" +
                                "- 결제 금액: %,d원\n" +
                                "- 결제 수단: %s\n" +
                                "- 결제 일시: %s\n\n" +
                                "감사합니다.",
                        patient.getPatientName(),
                        payment.getPaymentCurrentMoneyValue() != null ? payment.getPaymentCurrentMoneyValue() : 0L,
                        payment.getPaymentMethod() != null ? payment.getPaymentMethod().name() : "",
                        payment.getPaymentDate() != null ? payment.getPaymentDate().toString() : ""
                );

                Long paymentId = payment.getPaymentId();
                sendOnceSaved(paymentId, () -> sendCompleted(paymentId, patientEmail, subject, message));
            } else {
                log.debug("환자 이메일이 없어 알림을 발송하지 않습니다. PaymentId={}", payment.getPaymentId());
            }
        } catch (Exception e) {
            log.error("결제 완료 알림 발송 실패: PaymentId={}", payment.getPaymentId(), e);
        }
    }

    private void sendOnceSaved(Long paymentId, Runnable mail) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            mail.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    mailWorkers.execute(new WaitingMail(paymentId, mail));
                } catch (RejectedExecutionException full) {
                    log.error("보낼 메일이 밀려 결제 완료 알림을 보내지 못했습니다: PaymentId={}", paymentId, full);
                }
            }
        });
    }

    private void sendCompleted(Long paymentId, String patientEmail, String subject, String message) {
        try {
            notificationService.send(patientEmail, subject, message);
            log.info("결제 완료 알림 발송 성공: PaymentId={}", paymentId);
        } catch (Exception e) {
            log.error("결제 완료 알림 발송 실패: PaymentId={}", paymentId, e);
        }
    }

    @PreDestroy
    void finishWaitingMails() {
        mailWorkers.shutdown();
        try {
            if (!mailWorkers.awaitTermination(DRAIN_SECONDS, TimeUnit.SECONDS)) {
                int sending = mailWorkers.getActiveCount();
                log.error("서버를 끄기 전에 보내지 못한 결제 완료 알림이 있습니다: 보내던 수={} 기다리던 PaymentId={}", sending,
                        mailWorkers.shutdownNow().stream().map(mail -> ((WaitingMail) mail).paymentId()).toList());
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private record WaitingMail(Long paymentId, Runnable mail) implements Runnable {
        @Override
        public void run() {
            mail.run();
        }
    }

    private static ThreadPoolExecutor mailWorkers() {
        CustomizableThreadFactory threads = new CustomizableThreadFactory("payment-mail-");
        threads.setDaemon(true);
        ThreadPoolExecutor workers = new ThreadPoolExecutor(MAIL_WORKERS, MAIL_WORKERS, 1, TimeUnit.MINUTES,
                new ArrayBlockingQueue<>(WAITING_MAILS), threads);
        workers.allowCoreThreadTimeOut(true);
        return workers;
    }

    public void sendUnpaidNotification(PaymentEntity payment) {
        try {
            PatientEntity patient = payment.getPatientEntity();
            if (patient == null) {
                log.warn("환자 정보가 없어 알림을 발송할 수 없습니다. PaymentId={}", payment.getPaymentId());
                return;
            }

            if (payment.getPaymentRemainMoneyValue() == null) {
                log.info("본인부담금이 정해지지 않아 미납 알림을 발송하지 않습니다. PaymentId={}", payment.getPaymentId());
                return;
            }

            String patientEmail = UnreadableValue.orNull(patient.getPatientEmailValue());
            if (patientEmail != null && !patientEmail.isEmpty()) {
                String subject = "미납 안내";
                String message = String.format(
                        "안녕하세요 %s님,\n\n" +
                                "미납 금액이 있습니다.\n\n" +
                                "미납 정보:\n" +
                                "- 총 금액: %,d원\n" +
                                "- 미납 금액: %,d원\n" +
                                "- 결제 일시: %s\n\n" +
                                "빠른 시일 내에 결제 부탁드립니다.\n\n" +
                                "감사합니다.",
                        patient.getPatientName(),
                        payment.getPaymentTotalAmountValue() != null ? payment.getPaymentTotalAmountValue() : 0L,
                        payment.getPaymentRemainMoneyValue(),
                        payment.getPaymentDate() != null ? payment.getPaymentDate().toString() : ""
                );

                notificationService.send(patientEmail, subject, message);
                log.info("미납 알림 발송 성공: PaymentId={}", payment.getPaymentId());
            } else {
                log.debug("환자 이메일이 없어 알림을 발송하지 않습니다. PaymentId={}", payment.getPaymentId());
            }
        } catch (Exception e) {
            log.error("미납 알림 발송 실패: PaymentId={}", payment.getPaymentId(), e);
        }
    }
}

