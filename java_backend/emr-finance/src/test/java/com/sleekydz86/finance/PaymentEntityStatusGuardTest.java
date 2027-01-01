package com.sleekydz86.finance;

import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentEntityStatusGuardTest {

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"CANCELLED", "REFUNDED"})
    @DisplayName("취소되거나 환불된 결제는 부분 결제로 상태가 바뀌지 않는다")
    void partialPayIsRejectedForClosedPayment(PaymentStatus status) {
        // given
        PaymentEntity payment = payment(status);

        // when / then
        assertThatThrownBy(() -> payment.partialPay(Money.of(3000L)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(payment.getPaymentStatus()).isEqualTo(status);
        assertThat(payment.getPaymentCurrentMoneyValue()).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"UNPAID", "PARTIAL"})
    @DisplayName("미납이나 부분 결제 상태는 부분 결제를 받을 수 있다")
    void partialPayIsAllowedForOpenPayment(PaymentStatus status) {
        // given
        PaymentEntity payment = payment(status);

        // when
        payment.partialPay(Money.of(3000L));

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
        assertThat(payment.getPaymentCurrentMoneyValue()).isEqualTo(3000L);
    }

    @Test
    @DisplayName("진료비를 다시 계산해도 받은 금액은 유지되고 남은 금액은 본인부담금 기준이다")
    void recalculationKeepsReceivedAmount() {
        // given
        PaymentEntity payment = PaymentEntity.builder()
                .paymentStatus(PaymentStatus.PARTIAL)
                .paymentCurrentMoney(Money.of(1000L))
                .build();

        // when
        payment.initialize(Money.of(20000L), Money.of(6000L), Money.of(14000L), Money.zero());

        // then
        assertThat(payment.getPaymentCurrentMoneyValue()).isEqualTo(1000L);
        assertThat(payment.getPaymentRemainMoneyValue()).isEqualTo(5000L);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
    }

    @Test
    @DisplayName("다시 계산한 본인부담금을 이미 다 받았으면 완납이 되고 받은 금액이 없으면 미수납이다")
    void recalculationDecidesPaidOrUnpaid() {
        // given
        PaymentEntity received = PaymentEntity.builder()
                .paymentStatus(PaymentStatus.PARTIAL)
                .paymentCurrentMoney(Money.of(6000L))
                .build();
        PaymentEntity untouched = PaymentEntity.builder().paymentStatus(PaymentStatus.UNPAID).build();

        // when
        received.initialize(Money.of(20000L), Money.of(6000L), Money.of(14000L), Money.zero());
        untouched.initialize(Money.of(20000L), Money.of(6000L), Money.of(14000L), Money.zero());

        // then
        assertThat(received.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(received.getPaymentRemainMoneyValue()).isZero();
        assertThat(untouched.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(untouched.getPaymentRemainMoneyValue()).isEqualTo(6000L);
    }

    @Test
    @DisplayName("받은 금액이 총금액으로 남은 수납은 확인 대상이라 환불할 수 없다")
    void suspectRecordCannotBeRefunded() {
        // given
        PaymentEntity suspect = paid(10000L, 3000L, 10000L);

        // when
        // then
        assertThat(suspect.isAmountCheckRequired()).isTrue();
        assertThat(suspect.getRefundDueAmount()).isZero();
        assertThatThrownBy(() -> suspect.refund(Money.of(1000L), PaymentMethod.CASH))
                .isInstanceOf(IllegalStateException.class);
        assertThat(suspect.getPaymentCurrentMoneyValue()).isEqualTo(10000L);
    }

    @ParameterizedTest(name = "총액 {0} 본인부담 {1} 남은 금액 {2} 환불 {3}")
    @CsvSource({"10000,3000,7000,3000,true", "10000,3000,0,3000,false", "10000,3000,2000,1000,false", "10000,10000,4000,6000,false"})
    @DisplayName("받은 금액이 총금액으로 남았던 옛 수납을 환불한 것만 환불 확인 대상이다")
    void findsUncheckedRefund(long total, long selfPay, long current, long refunded, boolean expected) {
        // given
        PaymentEntity old = PaymentEntity.builder().paymentTotalAmount(Money.of(total)).paymentSelfPay(Money.of(selfPay))
                .paymentCurrentMoney(Money.of(current)).refundAmount(Money.of(refunded)).paymentStatus(PaymentStatus.REFUNDED).build();

        // when
        boolean found = old.isRefundCheckRequired();

        // then
        assertThat(found).isEqualTo(expected);
    }

    @Test
    @DisplayName("초과 수납은 초과한 금액 안에서 나누어 환불하고 환불액은 누적한다")
    void overpaymentRefundsWithinExcess() {
        // given
        PaymentEntity overpaid = paid(10000L, 3000L, 5000L);

        // when
        assertThatThrownBy(() -> overpaid.refund(Money.of(2001L), PaymentMethod.CASH))
                .isInstanceOf(IllegalArgumentException.class);
        overpaid.refund(Money.of(1500L), PaymentMethod.CASH);
        overpaid.refund(Money.of(500L), PaymentMethod.CASH);

        // then
        assertThat(overpaid.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(overpaid.getPaymentCurrentMoneyValue()).isEqualTo(3000L);
        assertThat(overpaid.getRefundAmountValue()).isEqualTo(2000L);
        assertThat(overpaid.getRefundDueAmount()).isZero();
    }

    @Test
    @DisplayName("확인되지 않은 환불 완료 수납은 추가 환불이 막힌다")
    void uncheckedRefundedPaymentCannotBeRefundedAgain() {
        // given
        PaymentEntity legacy = PaymentEntity.builder()
                .paymentStatus(PaymentStatus.REFUNDED)
                .paymentCurrentMoney(Money.of(7000L))
                .build();

        // when
        // then
        assertThat(legacy.getRefundableAmount()).isZero();
        assertThatThrownBy(() -> legacy.refund(Money.of(1000L), PaymentMethod.CASH))
                .isInstanceOf(IllegalStateException.class);
    }

    private PaymentEntity paid(long total, long selfPay, long current) {
        return PaymentEntity.builder()
                .paymentStatus(PaymentStatus.PAID)
                .paymentTotalAmount(Money.of(total))
                .paymentSelfPay(Money.of(selfPay))
                .paymentCurrentMoney(Money.of(current))
                .paymentRemainMoney(Money.zero())
                .build();
    }

    @Test
    @DisplayName("진료비가 없어지면 받은 금액 전체가 환불 필요로 남는다")
    void recalculationToZeroMarksReceivedAsRefundDue() {
        // given
        PaymentEntity payment = PaymentEntity.builder()
                .paymentStatus(PaymentStatus.PARTIAL)
                .paymentCurrentMoney(Money.of(1000L))
                .build();

        // when
        payment.initialize(Money.zero(), Money.zero(), Money.zero(), Money.zero());

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(payment.getRefundDueAmount()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("완납 뒤 본인부담금이 늘면 부족액이 남고 받은 금액은 유지된다")
    void increasedFeeReopensPaidPayment() {
        // given
        PaymentEntity payment = PaymentEntity.builder()
                .paymentStatus(PaymentStatus.PAID)
                .paymentCurrentMoney(Money.of(3000L))
                .build();

        // when
        payment.initialize(Money.of(20000L), Money.of(6000L), Money.of(14000L), Money.zero());

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
        assertThat(payment.getPaymentRemainMoneyValue()).isEqualTo(3000L);
        assertThat(payment.getPaymentCurrentMoneyValue()).isEqualTo(3000L);
    }

    @Test
    @DisplayName("본인부담금이 0원인 완납 건은 다시 계산해도 완납으로 남는다")
    void zeroSelfPaySettledPaymentStaysPaid() {
        // given
        PaymentEntity payment = PaymentEntity.builder().paymentStatus(PaymentStatus.PAID).build();

        // when
        payment.initialize(Money.of(20000L), Money.zero(), Money.of(20000L), Money.zero());

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(payment.getRefundDueAmount()).isZero();
    }

    @Test
    @DisplayName("계약 할인이 있어도 다시 계산할 수 있고 총금액과 구성 금액이 맞아야 한다")
    void recalculationAcceptsContractDiscount() {
        // given
        PaymentEntity payment = PaymentEntity.builder().paymentStatus(PaymentStatus.UNPAID).build();

        // when
        payment.initialize(Money.of(20000L), Money.of(5400L), Money.of(14000L), Money.of(600L));

        // then
        assertThat(payment.getPaymentRemainMoneyValue()).isEqualTo(5400L);
        assertThatThrownBy(() -> payment.initialize(Money.of(20000L), Money.of(5400L), Money.of(14000L), Money.zero()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private PaymentEntity payment(PaymentStatus status) {
        return PaymentEntity.builder()
                .paymentStatus(status)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(10000L))
                .paymentInsuranceMoney(Money.zero())
                .paymentCurrentMoney(Money.zero())
                .paymentAmount(Money.zero())
                .paymentRemainMoney(Money.of(10000L))
                .paymentMethod(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.now())
                .build();
    }
}
