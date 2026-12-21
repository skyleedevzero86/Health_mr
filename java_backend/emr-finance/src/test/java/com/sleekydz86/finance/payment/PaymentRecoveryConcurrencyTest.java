package com.sleekydz86.finance.payment;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.recovery.MissingPaymentQuery.MissingPayment;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminQuery;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminQuery.RecoveryCase;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminService;
import com.sleekydz86.finance.payment.recovery.RecoveryAttemptRecorder;
import com.sleekydz86.finance.payment.recovery.RecoveryCaseState;
import com.sleekydz86.finance.payment.recovery.TreatmentPaymentRecoveryJob;
import com.sleekydz86.finance.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRecoveryConcurrencyTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 자동_복구와_수동_재처리가_동시에_돌아도_결제는_한_건만_만들어지고_실패로_세지_않는다() throws Exception {
        AtomicInteger inserted = new AtomicInteger();
        CountDownLatch bothReady = new CountDownLatch(2);
        PaymentService paymentService = mock(PaymentService.class);
        doAnswer(call -> {
            bothReady.countDown();
            bothReady.await(2, TimeUnit.SECONDS);
            if (inserted.getAndIncrement() > 0) {
                throw new DataIntegrityViolationException("payment.treatment_id 고유키 충돌");
            }
            return null;
        }).when(paymentService).registerPayment(any(PaymentRegisterRequest.class));

        RecoveryAttemptRecorder recorder = mock(RecoveryAttemptRecorder.class);
        NotificationPublisher publisher = mock(NotificationPublisher.class);
        TreatmentPaymentRecoveryJob job = new TreatmentPaymentRecoveryJob(
                (limit, grace, max, lookback) -> List.of(new MissingPayment(5L, "T001")),
                paymentService, recorder, publisher, 50, 30, 3, 7);

        PaymentRecoveryAdminQuery query = mock(PaymentRecoveryAdminQuery.class);
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(
                new RecoveryCase(5L, LocalDateTime.now().minusDays(1), 0, null, null, RecoveryCaseState.PENDING)));
        PaymentRecoveryAdminService manual = new PaymentRecoveryAdminService(
                query, paymentService, recorder, mock(AuditService.class), 3, 7);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var autoResult = pool.submit(job::recover);
            var manualResult = pool.submit(() -> {
                TenantContext.setTenantIds(List.of("T001"));
                TenantContext.setTenantId("T001");
                try {
                    return manual.retry(1L, 5L);
                } finally {
                    TenantContext.clear();
                }
            });
            var auto = autoResult.get(5, TimeUnit.SECONDS);
            var outcome = manualResult.get(5, TimeUnit.SECONDS);

            assertEquals(1, auto.created() + auto.alreadyExists());
            assertEquals(0, auto.failed());
            boolean manualCreated = outcome == PaymentRecoveryAdminService.RetryOutcome.CREATED;
            assertEquals(1, (auto.created() == 1 ? 1 : 0) + (manualCreated ? 1 : 0));
            verify(recorder, never()).recordFailure(any(), any(), any());
        } finally {
            pool.shutdownNow();
        }
    }
}
