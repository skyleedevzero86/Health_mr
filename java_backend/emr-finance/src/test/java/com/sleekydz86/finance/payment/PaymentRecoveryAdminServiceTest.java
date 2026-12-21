package com.sleekydz86.finance.payment;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.lock.exception.LockAcquisitionException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminQuery;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminQuery.RecoveryCase;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminService;
import com.sleekydz86.finance.payment.recovery.RecoveryAttemptRecorder;
import com.sleekydz86.finance.payment.recovery.RecoveryCaseState;
import com.sleekydz86.finance.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRecoveryAdminServiceTest {

    private PaymentRecoveryAdminQuery query;
    private PaymentService paymentService;
    private RecoveryAttemptRecorder recorder;
    private AuditService auditService;
    private PaymentRecoveryAdminService service;

    private final RecoveryCase sample =
            new RecoveryCase(5L, LocalDateTime.now().minusDays(10), 3, "IllegalStateException", LocalDateTime.now(), RecoveryCaseState.EXCLUDED);

    @BeforeEach
    void setUp() {
        query = mock(PaymentRecoveryAdminQuery.class);
        paymentService = mock(PaymentService.class);
        recorder = mock(RecoveryAttemptRecorder.class);
        auditService = mock(AuditService.class);
        service = new PaymentRecoveryAdminService(query, paymentService, recorder, auditService, 3, 7);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 목록은_현재_기관_코드와_상태_조건으로만_조회하고_쪽_크기를_제한한다() {
        when(query.list(eq("T001"), eq(RecoveryCaseState.EXCLUDED), eq(3), eq(7), eq(100), eq(0))).thenReturn(List.of(sample));
        when(query.count("T001", RecoveryCaseState.EXCLUDED, 3, 7)).thenReturn(1L);

        var page = service.list(RecoveryCaseState.EXCLUDED, -1, 9999);

        assertEquals(1, page.items().size());
        assertEquals(100, page.size());
        assertEquals(0, page.page());
        verify(query).list(eq("T001"), eq(RecoveryCaseState.EXCLUDED), anyInt(), anyInt(), eq(100), eq(0));
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_조회하지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.list(null, 0, 20));
        assertThrows(ForbiddenException.class, () -> service.retry(1L, 5L));
        verify(query, never()).list(any(), any(), anyInt(), anyInt(), anyInt(), anyInt());
        verify(paymentService, never()).registerPayment(any());
    }

    @Test
    void 다른_기관이나_결제가_이미_있는_진료의_재처리는_404이고_결제를_만들지_않는다() {
        when(query.findOne("T001", 9L, 3, 7)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.retry(1L, 9L));
        verify(paymentService, never()).registerPayment(any());
        verify(auditService, never()).logAudit(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 재처리가_성공하면_결제를_한_번_만들고_감사_기록을_남긴다() {
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));

        var outcome = service.retry(1L, 5L);

        assertEquals(PaymentRecoveryAdminService.RetryOutcome.CREATED, outcome);
        verify(paymentService, org.mockito.Mockito.times(1)).registerPayment(any());
        verify(auditService).logAudit(eq(1L), eq("PAYMENT_RECOVERY_RETRY"), eq("Treatment"), eq("5"), any(), any(), any(), any(), eq("SUCCESS"));
    }

    @Test
    void 이미_결제가_있으면_이미_있음으로_답하고_실패_횟수를_올리지_않는다() {
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new DuplicateException("있음")).when(paymentService).registerPayment(any());

        assertEquals(PaymentRecoveryAdminService.RetryOutcome.ALREADY_EXISTS, service.retry(1L, 5L));
        verify(recorder, never()).recordFailure(any(), any(), any());
    }

    @Test
    void 잠금_경합은_다시_시도_안내이고_실패_횟수를_올리지_않는다() {
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new LockAcquisitionException("잠금")).when(paymentService).registerPayment(any());

        assertThrows(BusinessException.class, () -> service.retry(1L, 5L));
        verify(recorder, never()).recordFailure(any(), any(), any());
        verify(auditService).logAudit(eq(1L), any(), any(), any(), any(), any(), any(), any(), eq("FAILURE"));
    }

    @Test
    void 실제_업무_실패는_오류_종류만_기록하고_예외를_그대로_던진다() {
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new IllegalStateException("환자 홍길동")).when(paymentService).registerPayment(any());

        assertThrows(IllegalStateException.class, () -> service.retry(1L, 5L));
        verify(recorder).recordFailure(5L, "T001", "IllegalStateException");
    }
}
