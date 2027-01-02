package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class FeeRecalculationLossMySqlTest extends FeePaymentMySqlTestSupport {

    @Test
    @DisplayName("진료비를 고친 뒤 다시 계산하는 일이 사라져도 옛 금액으로는 완납되지 않고 바뀐 금액을 알려 준다")
    void lostRecalculationCannotBeCompletedWithOldAmount() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        PaymentAmountCheckException notice = catchThrowableOfType(PaymentAmountCheckException.class, () -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:30000:6000:0:6000");
        assertThat(collected(bill.paymentId())).isZero();
        assertThat(notice.getAmounts()).containsAllEntriesOf(Map.of("paymentTotalAmount", 30_000L, "paymentSelfPay", 6_000L, "paymentRemainMoney", 6_000L));
    }

    @Test
    @DisplayName("진료비를 지운 뒤 다시 계산하는 일이 사라져도 지우기 전 금액으로는 완납되지 않는다")
    void lostDeletionCannotBeCompletedWithOldAmount() {
        // given
        Bill bill = bill(10_000);
        Long extra = addFee(bill.treatmentId(), 5_000);
        until(() -> payment(bill.paymentId()).equals("UNPAID:15000:3000:0:3000"));
        withoutBackgroundWorkers(() -> {
            removeFee(extra);
            removeFee(bill.feeId());
        });

        // when
        Throwable thrown = catchThrowable(() -> complete(bill.paymentId(), 3_000, 3_000));

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:0:0:0:0");
        assertThat(collected(bill.paymentId())).isZero();
        assertThat(thrown).isInstanceOf(PaymentAmountCheckException.class);
    }

    @Test
    @DisplayName("다시 계산하는 일이 사라진 수납은 일부만 받는 것도 막고 바뀐 금액을 확인하면 그 금액으로 받는다")
    void lostRecalculationBlocksPartialCollectionUntilConfirmed() {
        // given
        Bill bill = bill(10_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 30_000));

        // when
        Throwable thrown = catchThrowable(() -> paymentController.updatePayment(bill.paymentId(),
                new PaymentUpdateRequest(500L, PaymentMethod.CASH, 2_000L, 2_000L), doctor()));
        String refused = payment(bill.paymentId());
        complete(bill.paymentId(), 6_000, 6_000);

        // then
        assertThat(thrown).isInstanceOf(PaymentAmountCheckException.class);
        assertThat(refused).isEqualTo("UNPAID:30000:6000:0:6000");
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:30000:6000:6000:0");
        assertThat(collected(bill.paymentId())).isEqualTo(6_000);
    }

    @Test
    @DisplayName("진료비를 고치는 중에 들어온 완납은 끝날 때까지 기다렸다가 옛 금액이면 거절한다")
    void completionDuringFeeChangeWaitsAndIsRefused() throws Exception {
        // given
        Bill bill = bill(10_000);

        // when
        Throwable thrown = whileOpen(() -> changeFee(bill.feeId(), 30_000), () -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        until(() -> payment(bill.paymentId()).equals("UNPAID:30000:6000:0:6000"));
        assertThat(thrown).isInstanceOf(PaymentAmountCheckException.class);
        assertThat(collected(bill.paymentId())).isZero();
    }

    @Test
    @DisplayName("수납을 등록하려고 자격을 묻는 동안 진료비가 늘면 늘어난 금액으로 등록한다")
    void registrationSeesFeeAddedDuringQualificationLookup() {
        // given
        Long treatmentId = finishedTreatment();
        addFee(treatmentId, 10_000);
        when(qualificationService.getVerifiedQualifications(anyLong())).thenAnswer(call -> {
            CompletableFuture.runAsync(() -> inHome(() -> addFee(treatmentId, 20_000))).join();
            return Mono.just(insured());
        });

        // when
        Long paymentId = registerPayment(treatmentId);

        // then
        assertThat(payment(paymentId)).isEqualTo("UNPAID:30000:6000:0:6000");
    }
}
