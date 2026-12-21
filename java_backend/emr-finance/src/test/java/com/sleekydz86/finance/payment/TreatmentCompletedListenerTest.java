package com.sleekydz86.finance.payment;

import com.sleekydz86.core.event.domain.TreatmentCompletedEvent;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import com.sleekydz86.finance.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TreatmentCompletedListenerTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("결제 자동 생성은 진료 완료가 커밋된 뒤에만 실행되도록 선언되어 있다")
    void paymentCreationIsDeclaredToRunOnlyAfterTreatmentCompletionCommit() throws Exception {
        // given
        Method method = TreatmentCompletedEventListener.class.getMethod("handleTreatmentCompleted", TreatmentCompletedEvent.class);

        // when
        TransactionalEventListener listener = method.getAnnotation(TransactionalEventListener.class);

        // then
        assertNotNull(listener);
        assertEquals(TransactionPhase.AFTER_COMMIT, listener.phase());
        assertNotNull(method.getAnnotation(Async.class));
        assertNull(method.getAnnotation(org.springframework.context.event.EventListener.class));
    }

    @Test
    @DisplayName("이벤트의 기관 코드로 결제를 만들고 끝나면 기관 정보를 비운다")
    void createsPaymentWithEventTenantAndClearsTenantContextAfterwards() {
        // given
        PaymentService paymentService = mock(PaymentService.class);
        AtomicReference<String> seen = new AtomicReference<>();
        doAnswer(call -> {
            seen.set(TenantContext.getTenantId());
            return null;
        }).when(paymentService).registerPayment(any());

        // when
        new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT", "T001"));

        // then
        ArgumentCaptor<PaymentRegisterRequest> captor = ArgumentCaptor.forClass(PaymentRegisterRequest.class);
        verify(paymentService).registerPayment(captor.capture());
        assertEquals(5L, captor.getValue().getTreatmentId());
        assertEquals("T001", seen.get());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    @DisplayName("결제 생성이 실패해도 기관 정보는 비워진다")
    void clearsTenantContextEvenWhenPaymentCreationFails() {
        // given
        PaymentService paymentService = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).when(paymentService).registerPayment(any());

        // when
        assertDoesNotThrow(() -> new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT", "T001")));

        // then
        assertNull(TenantContext.getTenantId());
    }

    @Test
    @DisplayName("기관 정보가 없는 이벤트로는 결제를 만들지 않는다")
    void doesNotCreatePaymentForEventWithoutTenant() {
        // given
        PaymentService paymentService = mock(PaymentService.class);

        // when
        new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT"));

        // then
        verify(paymentService, org.mockito.Mockito.never()).registerPayment(any());
        assertNull(TenantContext.getTenantId());
    }
}
