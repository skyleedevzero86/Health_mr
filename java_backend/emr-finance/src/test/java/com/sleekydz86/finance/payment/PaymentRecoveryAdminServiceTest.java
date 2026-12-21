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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    @DisplayName("목록은 현재 기관 코드와 상태 조건으로만 조회하고 쪽 크기를 제한한다")
    void listQueriesOnlyByCurrentTenantAndStateAndCapsPageSize() {
        // given
        when(query.list(eq("T001"), eq(RecoveryCaseState.EXCLUDED), eq(3), eq(7), eq(100), eq(0))).thenReturn(List.of(sample));
        when(query.count("T001", RecoveryCaseState.EXCLUDED, 3, 7)).thenReturn(1L);

        // when
        var page = service.list(RecoveryCaseState.EXCLUDED, -1, 9999);

        // then
        assertEquals(1, page.items().size());
        assertEquals(100, page.size());
        assertEquals(0, page.page());
        verify(query).list(eq("T001"), eq(RecoveryCaseState.EXCLUDED), anyInt(), anyInt(), eq(100), eq(0));
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 조회하지 않는다")
    void throwsForbiddenForAdminWithoutCurrentTenantAndDoesNotQuery() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException listThrown = assertThrows(ForbiddenException.class, () -> service.list(null, 0, 20));
        ForbiddenException retryThrown = assertThrows(ForbiddenException.class, () -> service.retry(1L, 5L));

        // then
        assertNotNull(listThrown);
        assertNotNull(retryThrown);
        verify(query, never()).list(any(), any(), anyInt(), anyInt(), anyInt(), anyInt());
        verify(paymentService, never()).registerPayment(any());
    }

    @Test
    @DisplayName("다른 기관이나 결제가 이미 있는 진료의 재처리는 404이고 결제를 만들지 않는다")
    void retryThrowsNotFoundForOtherTenantOrAlreadyPaidTreatmentAndCreatesNoPayment() {
        // given
        when(query.findOne("T001", 9L, 3, 7)).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.retry(1L, 9L));

        // then
        assertNotNull(thrown);
        verify(paymentService, never()).registerPayment(any());
        verify(auditService, never()).logAudit(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("재처리가 성공하면 결제를 한 번 만들고 감사 기록을 남긴다")
    void retrySuccessCreatesPaymentOnceAndWritesAuditLog() {
        // given
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));

        // when
        var outcome = service.retry(1L, 5L);

        // then
        assertEquals(PaymentRecoveryAdminService.RetryOutcome.CREATED, outcome);
        verify(paymentService, org.mockito.Mockito.times(1)).registerPayment(any());
        verify(auditService).logAudit(eq(1L), eq("PAYMENT_RECOVERY_RETRY"), eq("Treatment"), eq("5"), any(), any(), any(), any(), eq("SUCCESS"));
    }

    @Test
    @DisplayName("이미 결제가 있으면 이미 있음으로 답하고 실패 횟수를 올리지 않는다")
    void retryReturnsAlreadyExistsWithoutRecordingFailureWhenPaymentExists() {
        // given
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new DuplicateException("있음")).when(paymentService).registerPayment(any());

        // when
        var outcome = service.retry(1L, 5L);

        // then
        assertEquals(PaymentRecoveryAdminService.RetryOutcome.ALREADY_EXISTS, outcome);
        verify(recorder, never()).recordFailure(any(), any(), any());
    }

    @Test
    @DisplayName("잠금 경합은 다시 시도 안내이고 실패 횟수를 올리지 않는다")
    void retryThrowsBusinessExceptionOnLockContentionWithoutRecordingFailure() {
        // given
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new LockAcquisitionException("잠금")).when(paymentService).registerPayment(any());

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.retry(1L, 5L));

        // then
        assertNotNull(thrown);
        verify(recorder, never()).recordFailure(any(), any(), any());
        verify(auditService).logAudit(eq(1L), any(), any(), any(), any(), any(), any(), any(), eq("FAILURE"));
    }

    @Test
    @DisplayName("실제 업무 실패는 오류 종류만 기록하고 예외를 그대로 던진다")
    void retryRecordsOnlyFailureTypeAndRethrowsBusinessFailure() {
        // given
        when(query.findOne("T001", 5L, 3, 7)).thenReturn(Optional.of(sample));
        doThrow(new IllegalStateException("환자 홍길동")).when(paymentService).registerPayment(any());

        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> service.retry(1L, 5L));

        // then
        assertNotNull(thrown);
        verify(recorder).recordFailure(5L, "T001", "IllegalStateException");
    }
}
