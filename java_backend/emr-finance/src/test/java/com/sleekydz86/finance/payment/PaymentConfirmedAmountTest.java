package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentValidationService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentConfirmedAmountTest {

    private static final String CHECK = " 본인부담은 10,000원이고 받을 금액은 7,000원입니다. 금액을 확인한 뒤 다시 수납해 주세요.";

    private final PaymentValidationService validation = new PaymentValidationService();

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @ParameterizedTest(name = "본인부담 {0} 미수 잔액 {1}")
    @CsvSource({", , 화면에서 확인한 금액이 없어 수납하지 않았습니다.",
            "10000, , 화면에서 확인한 금액이 없어 수납하지 않았습니다.",
            ", 7000, 화면에서 확인한 금액이 없어 수납하지 않았습니다.",
            "10001, 7000, 화면에서 확인한 금액과 지금 금액이 달라 수납하지 않았습니다.",
            "10000, 10000, 화면에서 확인한 금액과 지금 금액이 달라 수납하지 않았습니다."})
    @DisplayName("확인한 금액이 없거나 하나라도 다르면 막고 지금 금액을 알려 준다")
    void missingOrDifferentAmountIsRefused(Long selfPay, Long remain, String reason) {
        // given
        PaymentEntity payment = payment(PaymentStatus.PARTIAL, 10_000L, 7_000L);

        // when
        PaymentAmountCheckException notice = catchThrowableOfType(PaymentAmountCheckException.class,
                () -> validation.validateConfirmedAmount(payment, selfPay, remain));

        // then
        assertThat(notice).hasMessage(reason + CHECK);
        assertThat(notice.getAmounts()).isEqualTo(Map.of("paymentStatus", PaymentStatus.PARTIAL, "paymentTotalAmount", 50_000L,
                "paymentSelfPay", 10_000L, "paymentCurrentMoney", 3_000L, "paymentRemainMoney", 7_000L));
    }

    @ParameterizedTest(name = "본인부담 {0} 미수 잔액 {1}")
    @CsvSource({"UNPAID, 10000, 10000", "PARTIAL, 10000, 7000", "UNPAID, 0, 0"})
    @DisplayName("확인한 본인부담과 미수 잔액이 지금 금액과 모두 같으면 0원이어도 막지 않는다")
    void sameAmountPasses(PaymentStatus status, long selfPay, long remain) {
        // given
        PaymentEntity payment = payment(status, selfPay, remain);

        // when & then
        assertThatCode(() -> validation.validateConfirmedAmount(payment, selfPay, remain)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = PaymentStatus.class, names = {"PAID", "CANCELLED", "REFUNDED"})
    @DisplayName("완납되거나 취소되거나 환불된 수납은 금액을 비교하지 않아 이미 처리됐거나 받을 수 없다는 답이 그대로 나간다")
    void closedPaymentIsNotCompared(PaymentStatus status) {
        // given
        PaymentEntity payment = payment(status, 10_000L, 0L);

        // when & then
        assertThatCode(() -> validation.validateConfirmedAmount(payment, null, null)).doesNotThrowAnyException();
        assertThatCode(() -> validation.validatePartialAmount(payment, 3_000L)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "저장된 본인부담 {0} 저장된 미수 잔액 {1}")
    @CsvSource({", ", "10000, ", ", 10000"})
    @DisplayName("저장된 금액이 비어 있으면 빈 금액끼리 같다고 보지 않고 막는다")
    void undecidedAmountIsNeverTreatedAsConfirmed(Long selfPay, Long remain) {
        // given
        PaymentEntity payment = payment(PaymentStatus.UNPAID, selfPay, remain);

        // when & then
        assertThatThrownBy(() -> validation.validateConfirmedAmount(payment, selfPay, remain)).isInstanceOf(BusinessException.class)
                .hasMessage("본인부담금이 정해지지 않아 수납할 수 없습니다. 자격 확인을 기다리는 기록이 없어 다시 시도해도 풀리지 않습니다. "
                        + "수납 번호를 시스템 관리자에게 알려 주세요.");
    }

    @ParameterizedTest(name = "이번에 받을 금액 {0}")
    @ValueSource(longs = {0, 7_000, 7_001})
    @DisplayName("이번에 받을 금액이 0원이거나 남은 금액보다 작지 않으면 까닭을 알리고 막는다")
    void partialAmountMustBeSmallerThanRemaining(long amount) {
        // given
        PaymentEntity payment = payment(PaymentStatus.PARTIAL, 10_000L, 7_000L);

        // when & then
        assertThatThrownBy(() -> validation.validatePartialAmount(payment, amount)).isInstanceOf(ValidationException.class)
                .hasMessage("이번에 받을 금액은 0원보다 크고 남은 금액 7,000원보다 작아야 합니다. 남은 금액을 모두 받으려면 수납 완료로 처리해 주세요.");
        assertThatCode(() -> validation.validatePartialAmount(payment, 6_999L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("비교할 때는 같았지만 돈을 받는 순간 금액이 달라 받지 못했으면 취소된 수납이라고 하지 않고 지금 금액을 알려 준다")
    void amountChangedAtLastMomentIsReported() {
        // given
        TenantContext.setTenantId("T001");
        PaymentRepository payments = mock();
        PaymentEntity seen = payment(PaymentStatus.UNPAID, 10_000L, 10_000L);
        PaymentEntity latest = payment(PaymentStatus.PARTIAL, 10_000L, 7_000L);
        when(payments.findByIdAndInttCdForUpdate(3L, "T001")).thenReturn(Optional.of(seen));
        when(payments.markPaidIfOpen(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
        when(payments.findDetailByIdAndInttCd(3L, "T001")).thenReturn(Optional.of(latest));
        PaymentService service = new PaymentService(payments, mock(), mock(), mock(), validation, mock(), mock(), mock(), mock(), mock(), mock());

        // when & then
        assertThatThrownBy(() -> service.completePayment(3L, new PaymentCompleteRequest(PaymentMethod.CASH, null, null, 10_000L, 10_000L)))
                .isInstanceOf(PaymentAmountCheckException.class).hasMessage("화면에서 확인한 금액과 지금 금액이 달라 수납하지 않았습니다." + CHECK);
    }

    private static PaymentEntity payment(PaymentStatus status, Long selfPay, Long remain) {
        return PaymentEntity.builder()
                .paymentId(3L)
                .paymentStatus(status)
                .paymentTotalAmount(Money.of(50_000L))
                .paymentSelfPay(selfPay == null ? null : Money.of(selfPay))
                .paymentCurrentMoney(selfPay == null || remain == null ? Money.zero() : Money.of(selfPay - remain))
                .paymentRemainMoney(remain == null ? null : Money.of(remain))
                .build();
    }
}
