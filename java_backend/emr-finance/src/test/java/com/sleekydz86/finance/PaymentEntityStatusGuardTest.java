package com.sleekydz86.finance;

import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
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
