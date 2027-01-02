package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.payment.dto.CoverageConfirmRequest;
import com.sleekydz86.finance.payment.dto.CoverageConfirmResponse;
import com.sleekydz86.finance.payment.dto.PaymentCancelRequest;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.payment.recovery.PaymentRecalculationRecoveryJob;
import com.sleekydz86.finance.payment.recovery.PaymentRecalculationRecoveryJob.RecoveryResult;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import com.sleekydz86.finance.payment.service.PaymentCoverageService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class FeeRecalculationRecoveryMySqlTest extends FeePaymentMySqlTestSupport {

    @Autowired
    private PaymentRecalculationRecoveryJob recoveryJob;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private PaymentCoverageService coverageService;
    @MockitoSpyBean
    private PaymentCalculationService calculationService;
    @MockitoSpyBean
    private PaymentService paymentService;
    @MockitoBean
    private NotificationPublisher notificationPublisher;
    private final AtomicInteger accepted = new AtomicInteger();
    private final AtomicInteger refused = new AtomicInteger();

    @Test
    @DisplayName("사라진 재계산은 표시가 남아 있어 복구 작업이 바뀐 진료비로 맞추고 다시 돌려도 금액이 그대로다")
    void lostRecalculationIsRecoveredOnce() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
        String lost = payment(bill.paymentId());
        List<String> marked = marks();

        // when
        RecoveryResult first = recoverLater();
        RecoveryResult second = recoverLater();

        // then
        assertThat(lost).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(marked).containsExactly("FEE_CHANGED:PENDING:0");
        assertThat(first).isEqualTo(new RecoveryResult(1, 1, 0, 0, 0));
        assertThat(second).isEqualTo(new RecoveryResult(0, 0, 0, 0, 0));
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:30000:6000:0:6000");
        assertThat(marks()).isEmpty();
    }

    @Test
    @DisplayName("완납 뒤 늘어난 진료비의 재계산이 사라져도 복구하면 부족액이 생기고 받은 돈과 거래 기록은 그대로다")
    void lostIncreaseAfterCompletionIsRecovered() {
        // given
        Bill bill = bill(10_000);
        complete(bill.paymentId(), 2_000, 2_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        recoverLater();
        markAgain(bill);
        recoverLater();

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("PARTIAL:30000:6000:2000:4000");
        assertThat(collected(bill.paymentId())).isEqualTo(2_000);
    }

    @Test
    @DisplayName("진료비 저장이 되돌아가면 표시도 남지 않고 정상으로 다시 계산된 수납에도 표시가 남지 않는다")
    void markFollowsFeeTransaction() {
        // given
        Bill bill = bill(10_000);

        // when
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            changeFee(bill.feeId(), 30_000);
            status.setRollbackOnly();
        });
        List<String> rolledBack = marks();
        changeFee(bill.feeId(), 20_000);

        // then
        until(() -> payment(bill.paymentId()).equals("UNPAID:20000:4000:0:4000"));
        assertThat(rolledBack).isEmpty();
        until(() -> marks().isEmpty());
    }

    @Test
    @DisplayName("재계산이 실패하면 실패 기록을 남겨 그동안 수납을 막고 다음 복구에서 맞춘다")
    void failedRecalculationBlocksCollectionUntilRecovered() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
        doThrow(new IllegalStateException("계산 중단")).when(calculationService).currentFees(anyLong());

        // when
        RecoveryResult failed = recoverLater();
        List<String> recorded = marks();
        Throwable refused = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));
        doCallRealMethod().when(calculationService).currentFees(anyLong());
        RecoveryResult recovered = recoverLater();

        // then
        assertThat(failed).isEqualTo(new RecoveryResult(1, 0, 0, 0, 1));
        assertThat(recorded).containsExactly("PROCESSING_FAILED:PENDING:1");
        verify(notificationPublisher).publish(argThat(draft -> draft.inttCd().equals(HOME)
                && draft.title().equals("수납 금액 재계산 실패") && draft.refId().equals(String.valueOf(bill.treatmentId()))));
        assertThat(refused).isNotNull();
        assertThat(collected(bill.paymentId())).isZero();
        assertThat(recovered).isEqualTo(new RecoveryResult(1, 1, 0, 0, 0));
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:30000:6000:0:6000");
    }

    @ParameterizedTest
    @CsvSource({"NON_COVERED, UNPAID:10000:10000:0:10000", "NULL, UNPAID:10000:0"})
    @DisplayName("총액은 같고 급여 구분만 바뀐 뒤 재계산이 사라져도 옛 본인부담금으로 수납하지 않는다")
    void coverageOnlyChangeIsNotCollectedAtOldAmount(String kind, String expected) {
        // given
        Bill bill = bill(10_000);
        Long other = type(10_000, kind.equals("NULL") ? null : kind);
        withoutBackgroundWorkers(() -> asStaff(doctor(), () -> medicalFeeService.updateMedicalFee(bill.feeId(),
                new MedicalFeeUpdateRequest(other, null, null, "항목을 잘못 골라 바로잡음"))));
        String lost = payment(bill.paymentId());

        // when
        Throwable refused = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(lost).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(refused).isNotNull();
        assertThat(collected(bill.paymentId())).isZero();
        assertThat(payment(bill.paymentId())).isEqualTo(expected);
    }

    @Test
    @DisplayName("급여 구분을 확인한 뒤 재계산이 실패하면 구분은 남고 수납은 막히며 다음 복구에서 금액이 정해진다")
    void failedRecalculationAfterCoverageConfirmIsRecovered() {
        // given
        Bill bill = waitingBill();
        doThrow(new IllegalStateException("계산 중단")).when(calculationService).currentFees(anyLong());

        // when
        CoverageConfirmResponse answer = confirm(bill, CoverageKind.NON_COVERED);
        Throwable blocked = catchThrowable(() -> complete(bill.paymentId(), 10_000, 10_000));
        doCallRealMethod().when(calculationService).currentFees(anyLong());
        recoverLater();
        complete(bill.paymentId(), 10_000, 10_000);

        // then
        assertThat(answer.amountDecided()).isFalse();
        assertThat(answer.message()).contains("급여 구분은 저장했지만");
        assertThat(blocked).isNotNull();
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:10000:10000:0");
        assertThat(marks()).containsExactly("PROCESSING_FAILED:RESOLVED:2");
    }

    @Test
    @DisplayName("급여 구분 확인과 진료비 수정과 수납과 취소가 한꺼번에 겹쳐도 교착 없이 끝나고 옛 금액으로 받은 돈이 없다")
    void coverageConfirmOverlapsWithOtherWork() throws Exception {
        // given
        List<Bill> bills = new ArrayList<>();
        List<Runnable> work = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Bill bill = waitingBill();
            bills.add(bill);
            work.add(() -> allowRefusal(() -> confirm(bill, CoverageKind.NON_COVERED)));
            work.add(() -> allowRefusal(() -> changeFee(bill.feeId(), 20_000)));
            work.add(() -> allowRefusal(() -> complete(bill.paymentId(), 2_000, 2_000)));
            work.add(() -> allowRefusal(() -> paymentService.cancelPayment(bill.paymentId(), cancelling())));
        }

        // when
        List<Throwable> errors = together(work);
        recoverLater();

        // then
        assertThat(errors).isEmpty();
        assertThat(bills).allSatisfy(bill -> {
            assertThat(collected(bill.paymentId())).isZero();
            String kind = jdbc.queryForObject("SELECT coverage_kind FROM medical_fee WHERE medical_fee_id = ?", String.class, bill.feeId());
            String now = payment(bill.paymentId());
            if (now.startsWith("UNPAID")) {
                long total = Long.parseLong(now.split(":")[1]);
                assertThat(now).isEqualTo(kind == null ? "UNPAID:" + total + ":0" : "UNPAID:" + total + ":" + total + ":0:" + total);
            } else {
                assertThat(now).startsWith("CANCELLED");
            }
        });
    }

    private Bill waitingBill() {
        Long treatmentId = finishedTreatment();
        Long feeId = addFee(treatmentId, 10_000, null);
        return new Bill(treatmentId, feeId, registerPayment(treatmentId));
    }

    private CoverageConfirmResponse confirm(Bill bill, CoverageKind kind) {
        return coverageService.confirm(doctor(), bill.treatmentId(), new CoverageConfirmRequest("처방 기록과 대조함",
                List.of(new CoverageConfirmRequest.FeeCoverage(bill.feeId(), kind))));
    }

    private static PaymentCancelRequest cancelling() {
        PaymentCancelRequest request = new PaymentCancelRequest();
        request.setCancelReason("접수 잘못");
        return request;
    }

    private static void allowRefusal(Runnable work) {
        try {
            work.run();
        } catch (com.sleekydz86.core.common.exception.custom.BaseException refused) {
            assertThat(refused.getHttpStatus()).isBetween(400, 409);
        }
    }

    @Test
    @DisplayName("계산 기준이 없어 다시 계산할 수 없는 수납은 금액을 바꾸지 않고 옛 금액 수납만 막으며 복구 작업이 되풀이하지 않는다")
    void paymentWithoutBasisStaysBlockedAndIsNotRepeated() {
        // given
        Bill bill = bill(10_000);
        jdbc.update("UPDATE payment SET self_pay_rate = NULL, contract_discount_rate = NULL WHERE payment_id = ?", bill.paymentId());
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        RecoveryResult first = recoverLater();
        RecoveryResult second = recoverLater();
        Throwable refused = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(first).isEqualTo(new RecoveryResult(1, 0, 1, 0, 0));
        assertThat(second.targets()).isZero();
        assertThat(refused).hasMessageContaining("진료비가 바뀌었는데 수납 금액에 아직 반영되지 않아");
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
    }

    @Test
    @DisplayName("취소한 수납은 진료비가 바뀌어도 금액을 바꾸지 않고 남은 표시만 정리한다")
    void cancelledPaymentIsLeftAlone() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
        paymentService.cancelPayment(bill.paymentId(), new PaymentCancelRequest("잘못 등록"));
        String cancelled = payment(bill.paymentId());

        // when
        recoverLater();

        // then
        assertThat(marks()).isEmpty();
        assertThat(payment(bill.paymentId())).isEqualTo(cancelled).startsWith("CANCELLED:10000");
    }

    @Test
    @DisplayName("자격을 늦게 확인해 금액을 정한 수납도 진료비가 바뀐 뒤 재계산이 사라지면 바뀐 진료비라고 알리고 금액을 맞춘다")
    void lateQualificationPaymentIsToldAboutFeeChange() {
        // given
        when(qualificationService.getVerifiedQualifications(anyLong())).thenReturn(Mono.error(new IllegalStateException("자격 조회 실패")));
        Bill bill = bill(10_000);
        when(qualificationService.getVerifiedQualifications(anyLong())).thenReturn(Mono.just(insured()));
        Throwable decided = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        Throwable changed = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(decided).hasMessageStartingWith("자격을 확인해 금액을 다시 계산했습니다.");
        assertThat(changed).hasMessageStartingWith("바뀐 진료비로 금액을 다시 계산했습니다.");
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:30000:6000:0:6000");
        assertThat(marks()).allSatisfy(mark -> assertThat(mark).contains(":RESOLVED:"));
    }

    @Test
    @DisplayName("진료비 항목이 하나도 없는 옛 수납은 총액이 있어도 막거나 0원으로 바꾸지 않고 예전처럼 받는다")
    void oldPaymentWithoutFeeRowsIsStillCollected() {
        // given
        Bill bill = bill(10_000);
        jdbc.update("DELETE FROM medical_fee WHERE treatment_id = ?", bill.treatmentId());

        // when
        complete(bill.paymentId(), 2_000, 2_000);

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
    }

    @Test
    @DisplayName("다른 병원 직원이 완납을 보내면 없는 수납으로 답하고 금액 안내도 재계산도 하지 않는다")
    void otherHospitalCannotTriggerRecalculation() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        enter(OTHER);
        Throwable thrown = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));
        enter(HOME);

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(marks()).containsExactly("FEE_CHANGED:PENDING:0");
    }

    @Test
    @DisplayName("진료비가 줄어 재계산이 완납으로 바꿀 때 저장이 되돌아가면 메일을 보내지 않고 저장되면 한 통만 보낸다")
    void recalculatedCompletionMailFollowsCommit() {
        // given
        Bill bill = bill(30_000);
        paymentController.updatePayment(bill.paymentId(), new PaymentUpdateRequest(2_000L, PaymentMethod.CASH, 6_000L, 6_000L), doctor());
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 10_000));
        clearInvocations(mailSender);
        AtomicInteger reached = new AtomicInteger();
        doAnswer(call -> {
            call.callRealMethod();
            reached.incrementAndGet();
            throw new IllegalStateException("메일을 맡긴 뒤 저장 중단");
        }).when(paymentService).afterRecalculation(any(), eq(true));

        // when
        recoverLater();
        verify(mailSender, after(500).never()).send(any(SimpleMailMessage.class));
        String rolledBack = payment(bill.paymentId());
        doCallRealMethod().when(paymentService).afterRecalculation(any(), anyBoolean());
        recoverLater();
        markAgain(bill);
        recoverLater();

        // then
        assertThat(reached).hasValue(1);
        assertThat(rolledBack).isEqualTo("PARTIAL:30000:6000:2000:4000");
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
        verify(mailSender, after(1_000).times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("취소한 수납에 남은 표시를 서버 네 대가 한꺼번에 정리해도 실패로 적거나 직원에게 알리지 않는다")
    void fourServersClearCancelledMark() throws Exception {
        // given
        for (int round = 0; round < 10; round++) {
            Bill bill = bill(10_000);
            withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
            jdbc.update("UPDATE payment SET payment_status = 'CANCELLED' WHERE payment_id = ?", bill.paymentId());
        }
        jdbc.update("UPDATE payment_recalculation_issue SET updated_at = NOW(6) - INTERVAL 1 HOUR");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService servers = Executors.newFixedThreadPool(4);

        // when
        List<Future<RecoveryResult>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            results.add(servers.submit(() -> {
                start.await();
                return recoveryJob.recover();
            }));
        }
        start.countDown();
        int failed = 0;
        for (Future<RecoveryResult> one : results) {
            failed += one.get(60, TimeUnit.SECONDS).failed();
        }
        servers.shutdown();

        // then
        assertThat(failed).isZero();
        assertThat(marks()).isEmpty();
        verify(notificationPublisher, never()).publish(argThat(draft -> draft.title().equals("수납 금액 재계산 실패")));
    }

    @Test
    @DisplayName("다른 작업이 행을 잠그고 있어 이번에 복구하지 못하면 실패로 적지 않고 표시를 남겨 다음 주기에 맞춘다")
    void busyRowIsLeftForNextTurn() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
        doThrow(new CannotAcquireLockException("잠금 경합")).when(calculationService).currentFees(bill.treatmentId());

        // when
        RecoveryResult busy = recoverLater();
        List<String> left = marks();
        doCallRealMethod().when(calculationService).currentFees(bill.treatmentId());
        RecoveryResult next = recoverLater();

        // then
        assertThat(busy).isEqualTo(new RecoveryResult(1, 0, 0, 1, 0));
        assertThat(left).containsExactly("FEE_CHANGED:PENDING:0");
        assertThat(next.recovered()).isEqualTo(1);
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:30000:6000:0:6000");
        verify(notificationPublisher, never()).publish(argThat(draft -> draft.title().equals("수납 금액 재계산 실패")));
    }

    @Test
    @DisplayName("서버 네 대가 같은 표시를 한꺼번에 복구해도 금액과 받은 돈이 한 번 계산한 것과 같다")
    void fourServersRecoverTogether() throws Exception {
        // given
        Bill bill = bill(10_000);
        complete(bill.paymentId(), 2_000, 2_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));
        age();

        // when
        List<Throwable> errors = together(List.of(recoveryJob::recover, recoveryJob::recover, recoveryJob::recover, recoveryJob::recover));

        // then
        assertThat(errors).isEmpty();
        assertThat(payment(bill.paymentId())).isEqualTo("PARTIAL:30000:6000:2000:4000");
        assertThat(marks()).isEmpty();
    }

    @Test
    @DisplayName("진료비 수정과 일부 수납과 완납과 복구가 계속 겹쳐도 교착 없이 끝나고 총액은 진료비 합과 같고 받은 돈은 거래 기록과 같다")
    void overlappingChangesKeepAmountsConsistent() throws Exception {
        // given
        Bill bill = bill(10_000);
        List<Runnable> work = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            long fee = 10_000L + i * 5_000L;
            work.add(() -> changeFee(bill.feeId(), fee));
            work.add(() -> collectShownAmount(bill.paymentId(), 100));
            work.add(() -> collectShownAmount(bill.paymentId(), 0));
            work.add(() -> {
                age();
                recoveryJob.recover();
            });
        }

        // when
        List<Throwable> errors = together(work);
        until(() -> jdbc.queryForObject("SELECT COUNT(*) FROM payment p WHERE p.payment_id = ? AND p.payment_total_amount = "
                + "(SELECT SUM(f.medical_fee_amount * f.quantity) FROM medical_fee f WHERE f.treatment_id = p.treatment_id)", Long.class, bill.paymentId()) == 1);
        recoverLater();

        // then
        assertThat(errors).isEmpty();
        assertThat(marks()).isEmpty();
        assertThat(accepted.get()).as("받은 횟수").isGreaterThan(1);
        assertThat(refused.get()).as("금액이 바뀌어 거절한 횟수").isPositive();
        assertThat(collected(bill.paymentId())).isPositive().isEqualTo(
                jdbc.queryForObject("SELECT payment_current_money FROM payment WHERE payment_id = ?", Long.class, bill.paymentId()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE payment_id = ? AND payment_self_pay = ROUND(payment_total_amount * 0.2) "
                + "AND payment_remain_money = GREATEST(payment_self_pay - payment_current_money, 0)", Long.class, bill.paymentId())).isEqualTo(1);
    }

    private void collectShownAmount(Long paymentId, long part) {
        for (int tries = 0; tries < 20; tries++) {
            var shown = jdbc.queryForMap("SELECT payment_self_pay AS self_pay, payment_remain_money AS remain FROM payment WHERE payment_id = ?", paymentId);
            long selfPay = ((Number) shown.get("self_pay")).longValue();
            long remain = ((Number) shown.get("remain")).longValue();
            if (remain == 0) {
                return;
            }
            try {
                if (part > 0) {
                    paymentController.updatePayment(paymentId, new PaymentUpdateRequest(part, PaymentMethod.CASH, selfPay, remain), doctor());
                } else {
                    complete(paymentId, selfPay, remain);
                }
                accepted.incrementAndGet();
                return;
            } catch (PaymentAmountCheckException changed) {
                refused.incrementAndGet();
            } catch (com.sleekydz86.core.common.exception.custom.BusinessException finished) {
                assertThat(finished).hasMessageMatching("완납된 결제는 수정할 수 없습니다.|진료비가 바뀌었는데 수납 금액에 아직 반영되지 않아.*");
                refused.incrementAndGet();
            }
        }
    }

    private static List<Throwable> together(List<Runnable> work) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            List<Future<Throwable>> sent = work.stream().map(one -> workers.submit(() -> {
                start.await();
                return catchThrowable(() -> inHome(one));
            })).toList();
            start.countDown();
            List<Throwable> errors = new ArrayList<>();
            for (Future<Throwable> one : sent) {
                Throwable error = one.get(60, TimeUnit.SECONDS);
                if (error != null) {
                    errors.add(error);
                }
            }
            return errors;
        } finally {
            workers.shutdownNow();
        }
    }

    private RecoveryResult recoverLater() {
        age();
        try {
            return recoveryJob.recover();
        } finally {
            enter(HOME);
        }
    }

    private void markAgain(Bill bill) {
        jdbc.update("DELETE FROM payment_recalculation_issue WHERE payment_id = ?", bill.paymentId());
        jdbc.update("INSERT INTO payment_recalculation_issue (intt_cd, payment_id, treatment_id, reason, status, failure_count, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'FEE_CHANGED', 'PENDING', 0, NOW(6), NOW(6))", HOME, bill.paymentId(), bill.treatmentId());
    }

    private void age() {
        jdbc.update("UPDATE payment_recalculation_issue SET updated_at = updated_at - INTERVAL 1 HOUR");
    }

    private List<String> marks() {
        return jdbc.queryForList("SELECT CONCAT_WS(':', reason, status, failure_count) FROM payment_recalculation_issue ORDER BY issue_id", String.class);
    }
}
