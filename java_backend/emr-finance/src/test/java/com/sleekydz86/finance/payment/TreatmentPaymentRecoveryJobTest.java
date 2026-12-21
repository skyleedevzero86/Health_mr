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
import org.junit.jupiter.api.DisplayName;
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
    @DisplayName("누락된 진료마다 해당 기관 정보로 결제를 만들고 끝나면 비운다")
    void createsPaymentPerMissingTreatmentWithTenantAndClearsContext() {
        // given
        PaymentService service = mock(PaymentService.class);
        List<String> seen = new ArrayList<>();
        doAnswer(call -> {
            seen.add(TenantContext.getTenantId() + ":" + call.<PaymentRegisterRequest>getArgument(0).getTreatmentId());
            return null;
        }).when(service).registerPayment(any());

        // when
        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T002")).recover();

        // then
        assertEquals(List.of("T001:1", "T002:2"), seen);
        assertEquals(2, result.created());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    @DisplayName("이미 결제가 있으면 중복으로 세고 다시 만들지 않는다")
    void countsExistingPaymentAsAlreadyExistsWithoutRecreating() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new DuplicateException("이미 결제 정보가 등록된 진료입니다.")).when(service).registerPayment(any());

        // when
        var result = job(service, new MissingPayment(1L, "T001")).recover();

        // then
        assertEquals(1, result.alreadyExists());
        assertEquals(0, result.created());
        assertEquals(0, result.failed());
    }

    @Test
    @DisplayName("한 건이 실패해도 다음 건을 계속 처리한다")
    void continuesProcessingNextItemWhenOneFails() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).doReturn(null).when(service).registerPayment(any());

        // when
        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001")).recover();

        // then
        assertEquals(1, result.failed());
        assertEquals(1, result.created());
        verify(service, times(2)).registerPayment(any());
        assertNull(TenantContext.getTenantId());
    }

    @Test
    @DisplayName("누락이 없으면 아무것도 하지 않는다")
    void doesNothingWhenNothingIsMissing() {
        // given
        PaymentService service = mock(PaymentService.class);

        // when
        var result = job(service).recover();

        // then
        assertEquals(0, result.targets());
        verify(service, times(0)).registerPayment(any());
    }

    @Test
    @DisplayName("같은 작업을 반복 실행해도 이미 생긴 결제는 다시 만들지 않는다")
    void repeatedRunDoesNotRecreateExistingPayment() {
        // given
        PaymentService service = mock(PaymentService.class);
        doAnswer(call -> null).doThrow(new DuplicateException("이미 있음")).when(service).registerPayment(any());
        TreatmentPaymentRecoveryJob job = job(service, new MissingPayment(1L, "T001"));

        // when
        var first = job.recover();
        var second = job.recover();

        // then
        assertEquals(1, first.created());
        assertEquals(1, second.alreadyExists());
        assertEquals(0, second.created());
    }

    @Test
    @DisplayName("실패하면 오류 종류만 기록하고 이미 있음이나 성공은 기록하지 않는다")
    void recordsOnlyFailureTypeAndSkipsDuplicateAndSuccess() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("환자 홍길동 정보")).doThrow(new DuplicateException("있음")).doReturn(null)
                .when(service).registerPayment(any());

        // when
        job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001"), new MissingPayment(3L, "T001")).recover();

        // then
        verify(recorder, times(1)).recordFailure(1L, "T001", "IllegalStateException");
        verify(recorder, times(1)).recordFailure(any(), any(), any());
    }

    @Test
    @DisplayName("실패 기록 저장이 실패해도 다음 건을 계속 처리한다")
    void continuesProcessingWhenRecordingFailureAlsoFails() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new IllegalStateException("실패")).doReturn(null).when(service).registerPayment(any());
        doThrow(new IllegalStateException("저장 실패")).when(recorder).recordFailure(any(), any(), any());

        // when
        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001")).recover();

        // then
        assertEquals(1, result.failed());
        assertEquals(1, result.created());
    }

    @Test
    @DisplayName("조회에 최대 시도 횟수를 넘겨 한도에 닿은 건은 제외시킨다")
    void passesMaxAttemptsAndLookbackToQueryToExcludeExhaustedItems() {
        // given
        PaymentService service = mock(PaymentService.class);
        List<Integer> seen = new ArrayList<>();
        MissingPaymentQuery query = (limit, grace, maxAttempts, lookback) -> {
            seen.add(maxAttempts);
            seen.add(lookback);
            return List.of();
        };

        // when
        new TreatmentPaymentRecoveryJob(query, service, recorder, mock(com.sleekydz86.domain.notification.service.NotificationPublisher.class), 50, 30, 3, 7).recover();

        // then
        assertEquals(List.of(3, 7), seen);
    }

    @Test
    @DisplayName("잠금 경합은 실패 횟수로 세지 않고 경합으로만 센다")
    void countsLockContentionAsLockBusyNotAsFailure() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new com.sleekydz86.core.lock.exception.LockAcquisitionException("잠금"))
                .doThrow(new org.springframework.dao.CannotAcquireLockException("대기 초과"))
                .doReturn(null).when(service).registerPayment(any());

        // when
        var result = job(service, new MissingPayment(1L, "T001"), new MissingPayment(2L, "T001"), new MissingPayment(3L, "T001")).recover();

        // then
        assertEquals(2, result.lockBusy());
        assertEquals(0, result.failed());
        assertEquals(1, result.created());
        verify(recorder, times(0)).recordFailure(any(), any(), any());
    }

    @Test
    @DisplayName("고유키 충돌은 이미 있음으로 보고 실패로 세지 않는다")
    void treatsUniqueKeyViolationAsAlreadyExistsNotFailure() {
        // given
        PaymentService service = mock(PaymentService.class);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("중복")).when(service).registerPayment(any());

        // when
        var result = job(service, new MissingPayment(1L, "T001")).recover();

        // then
        assertEquals(1, result.alreadyExists());
        assertEquals(0, result.failed());
        verify(recorder, times(0)).recordFailure(any(), any(), any());
    }
}
