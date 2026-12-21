package com.sleekydz86.finance.payment;

import com.sleekydz86.core.event.domain.TreatmentCompletedEvent;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import com.sleekydz86.finance.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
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
    void 결제_자동_생성은_진료_완료가_커밋된_뒤에만_실행되도록_선언되어_있다() throws Exception {
        Method method = TreatmentCompletedEventListener.class.getMethod("handleTreatmentCompleted", TreatmentCompletedEvent.class);

        TransactionalEventListener listener = method.getAnnotation(TransactionalEventListener.class);
        assertNotNull(listener);
        assertEquals(TransactionPhase.AFTER_COMMIT, listener.phase());
        assertNotNull(method.getAnnotation(Async.class));
        assertNull(method.getAnnotation(org.springframework.context.event.EventListener.class));
    }

    @Test
    void 이벤트의_기관_코드로_결제를_만들고_끝나면_기관_정보를_비운다() {
        PaymentService paymentService = mock(PaymentService.class);
        AtomicReference<String> seen = new AtomicReference<>();
        doAnswer(call -> {
            seen.set(TenantContext.getTenantId());
            return null;
        }).when(paymentService).registerPayment(any());

        new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT", "T001"));

        ArgumentCaptor<PaymentRegisterRequest> captor = ArgumentCaptor.forClass(PaymentRegisterRequest.class);
        verify(paymentService).registerPayment(captor.capture());
        assertEquals(5L, captor.getValue().getTreatmentId());
        assertEquals("T001", seen.get());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    void 결제_생성이_실패해도_기관_정보는_비워진다() {
        PaymentService paymentService = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).when(paymentService).registerPayment(any());

        assertDoesNotThrow(() -> new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT", "T001")));

        assertNull(TenantContext.getTenantId());
    }

    @Test
    void 기관_정보가_없는_이벤트로는_결제를_만들지_않는다() {
        PaymentService paymentService = mock(PaymentService.class);

        new TreatmentCompletedEventListener(paymentService)
                .handleTreatmentCompleted(new TreatmentCompletedEvent(5L, 1L, "OUTPATIENT"));

        verify(paymentService, org.mockito.Mockito.never()).registerPayment(any());
        assertNull(TenantContext.getTenantId());
    }
}
