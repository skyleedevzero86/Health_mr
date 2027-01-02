package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.notification.service.NotificationService;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class PaymentMailWorkerTest {

    private final NotificationService mail = mock(NotificationService.class);
    private final PaymentNotificationService notifications = new PaymentNotificationService(mail);
    private final List<String> senders = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void openTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void closeTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    @DisplayName("저장이 확정되기 전에는 보내지 않고 확정되지 못하면 끝까지 보내지 않는다")
    void nothingIsSentWithoutCommit() {
        // given
        notifications.sendPaymentCompletedNotification(payment());

        // when
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(one -> one.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        notifications.finishWaitingMails();

        // then
        verify(mail, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("서버를 정상으로 끄면 기다리던 안내 메일을 마저 보내고 수납을 처리한 작업자가 아닌 메일 작업자가 보낸다")
    void normalShutdownSendsWaitingMails() {
        // given
        doAnswer(call -> {
            Thread.sleep(50);
            return senders.add(Thread.currentThread().getName());
        }).when(mail).send(anyString(), anyString(), anyString());
        for (int i = 0; i < 10; i++) {
            notifications.sendPaymentCompletedNotification(payment());
        }

        // when
        commit();
        notifications.finishWaitingMails();

        // then
        assertThat(senders).hasSize(10).allSatisfy(name -> assertThat(name).startsWith("payment-mail-"));
    }

    @Test
    @DisplayName("메일 서버가 답하지 않아 기다리는 메일이 가득 차도 완납 처리에는 오류를 돌려주지 않고 넘친 메일만 버린다")
    void fullQueueDropsOnlyOverflow() {
        // given
        CountDownLatch answer = new CountDownLatch(1);
        doAnswer(call -> {
            answer.await(20, TimeUnit.SECONDS);
            return senders.add(Thread.currentThread().getName());
        }).when(mail).send(anyString(), anyString(), anyString());
        for (int i = 0; i < 205; i++) {
            notifications.sendPaymentCompletedNotification(payment());
        }

        // when
        assertThatCode(this::commit).doesNotThrowAnyException();
        answer.countDown();
        notifications.finishWaitingMails();

        // then
        assertThat(senders).hasSize(202);
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private static PaymentEntity payment() {
        return PaymentEntity.builder()
                .paymentId(1L)
                .patientEntity(PatientEntity.builder().patientName("남도현").patientEmail(Email.of("patient@example.com")).build())
                .paymentStatus(PaymentStatus.PAID)
                .paymentCurrentMoney(Money.of(2_000L))
                .paymentMethod(PaymentMethod.CASH)
                .build();
    }
}
