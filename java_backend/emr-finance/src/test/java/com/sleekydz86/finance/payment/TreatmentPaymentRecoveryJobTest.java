package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.recovery.MissingPaymentQuery;
import com.sleekydz86.finance.payment.recovery.MissingPaymentQuery.MissingPayment;
import com.sleekydz86.finance.payment.recovery.RecoveryAttemptRecorder;
import com.sleekydz86.finance.payment.recovery.TreatmentPaymentRecoveryJob;
import com.sleekydz86.finance.payment.service.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class TreatmentPaymentRecoveryJobTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private final RecoveryAttemptRecorder recorder = mock(RecoveryAttemptRecorder.class);

    private TreatmentPaymentRecoveryJob job(PaymentService service, MissingPayment... items) {
        return job(service, recorder, items);
    }

    private TreatmentPaymentRecoveryJob job(PaymentService service, RecoveryAttemptRecorder recorder, MissingPayment... items) {
        MissingPaymentQuery query = (limit, grace, maxAttempts, lookback) -> List.of(items);
        return new TreatmentPaymentRecoveryJob(query, service, recorder, mock(com.sleekydz86.domain.notification.service.NotificationPublisher.class), 50, 30, 3, 7);
    }

    @Test
    void 누락된_진료마다_해당_기관_정보로_결제를_만들고_끝나면_비운다() {
        PaymentService service = mock(PaymentService.class);
        List<String> seen = new ArrayList<>();
        doAnswer(call -> {
            seen.add(TenantContext.getTenantId() + ":" + call.<PaymentRegisterRequest>getArgument(0).getTreatmentId());
            return null;
        }).when(service).registerPayment(any());

        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T002")).recover();

        assertEquals(List.of("T001:1", "T002:2"), seen);
        assertEquals(2, result.created());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    void 이미_결제가_있으면_중복으로_세고_다시_만들지_않는다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new DuplicateException("이미 결제 정보가 등록된 진료입니다.")).when(service).registerPayment(any());

        var result = job(service, new MissingPayment(1L, "T001")).recover();

        assertEquals(1, result.alreadyExists());
        assertEquals(0, result.created());
        assertEquals(0, result.failed());
    }

    @Test
    void 한_건이_실패해도_다음_건을_계속_처리한다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).doReturn(null).when(service).registerPayment(any());

        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001")).recover();

        assertEquals(1, result.failed());
        assertEquals(1, result.created());
        verify(service, times(2)).registerPayment(any());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    void 누락이_없으면_아무것도_하지_않는다() {
        PaymentService service = mock(PaymentService.class);

        var result = job(service).recover();

        assertEquals(0, result.targets());
        verify(service, times(0)).registerPayment(any());
    }

    @Test
    void 같은_작업을_반복_실행해도_이미_생긴_결제는_다시_만들지_않는다() {
        PaymentService service = mock(PaymentService.class);
        doAnswer(call -> null).doThrow(new DuplicateException("이미 있음")).when(service).registerPayment(any());
        TreatmentPaymentRecoveryJob job = job(service, new MissingPayment(1L, "T001"));

        var first = job.recover();
        var second = job.recover();

        assertEquals(1, first.created());
        assertEquals(1, second.alreadyExists());
        assertEquals(0, second.created());
    }

    @Test
    void 실패하면_오류_종류만_기록하고_이미_있음이나_성공은_기록하지_않는다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("환자 홍길동 정보")).doThrow(new DuplicateException("있음")).doReturn(null)
                .when(service).registerPayment(any());

        job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001"), new MissingPayment(3L, "T001")).recover();

        verify(recorder, times(1)).recordFailure(1L, "T001", "IllegalStateException");
        verify(recorder, times(1)).recordFailure(any(), any(), any());
    }

    @Test
    void 실패_기록_저장이_실패해도_다음_건을_계속_처리한다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).doReturn(null).when(service).registerPayment(any());
        doThrow(new IllegalStateException("저장 실패")).when(recorder).recordFailure(any(), any(), any());

        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001")).recover();

        assertEquals(1, result.failed());
        assertEquals(1, result.created());
    }

    @Test
    void 조회에_최대_시도_횟수를_넘겨_한도에_닿은_건은_제외시킨다() {
        PaymentService service = mock(PaymentService.class);
        List<Integer> seen = new ArrayList<>();
        MissingPaymentQuery query = (limit, grace, maxAttempts, lookback) -> {
            seen.add(maxAttempts);
            seen.add(lookback);
            return List.of();
        };

        new TreatmentPaymentRecoveryJob(query, service, recorder, mock(com.sleekydz86.domain.notification.service.NotificationPublisher.class), 50, 30, 3, 7).recover();

        assertEquals(List.of(3, 7), seen);
    }

    @Test
    void 잠금_경합은_실패_횟수로_세지_않고_경합으로만_센다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new com.sleekydz86.core.lock.exception.LockAcquisitionException("잠금"))
                .doThrow(new org.springframework.dao.CannotAcquireLockException("대기 초과"))
                .doReturn(null).when(service).registerPayment(any());

        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001"), new MissingPayment(3L, "T001")).recover();

        assertEquals(2, result.lockBusy());
        assertEquals(0, result.failed());
        assertEquals(1, result.created());
        verify(recorder, times(0)).recordFailure(any(), any(), any());
    }

    @Test
    void 고유키_충돌은_이미_있음으로_보고_실패로_세지_않는다() {
        PaymentService service = mock(PaymentService.class);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("중복")).when(service).registerPayment(any());

        var result = job(service, new MissingPayment(1L, "T001")).recover();

        assertEquals(1, result.alreadyExists());
        assertEquals(0, result.failed());
        verify(recorder, times(0)).recordFailure(any(), any(), any());
    }
}
