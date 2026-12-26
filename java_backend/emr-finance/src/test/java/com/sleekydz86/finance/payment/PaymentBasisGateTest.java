package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.payment.exception.QualificationTypeException;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository.QualificationWait;
import com.sleekydz86.finance.payment.service.PaymentBasisGate;
import com.sleekydz86.finance.payment.service.PaymentRecalculationService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PaymentBasisGateTest {

    private final PaymentRecalculationIssueRepository issues = mock();
    private final PaymentRecalculationService recalculation = mock();
    private final PaymentBasisGate gate = new PaymentBasisGate(issues, recalculation);

    @BeforeEach
    void enterHospital() {
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @ParameterizedTest(name = "{0} 받은 돈 {1} 받을 금액 {2}")
    @CsvSource({"UNPAID, 0, 10000", "PARTIAL, 3000, 7000", "PAID, 10000, 0"})
    @DisplayName("이번 요청에서 자격을 다시 확인해 금액이 정해지면 그 사이 다른 직원이 받았더라도 넘기지 않고 지금 금액을 알려 준다")
    void amountDecidedByThisRequestIsAlwaysAsked(PaymentStatus status, long received, long remain) {
        // given
        QualificationWait before = wait(PaymentStatus.UNPAID, RecalculationIssueStatus.PENDING, 0, 0);
        QualificationWait after = wait(status, RecalculationIssueStatus.RESOLVED, received, remain);
        when(issues.findQualificationWait(3L)).thenReturn(Optional.of(before), Optional.of(after));

        // when
        PaymentAmountCheckException notice = catchThrowableOfType(PaymentAmountCheckException.class, () -> gate.requireDecidedBasis(3L));

        // then
        verify(recalculation).recalculate(5L);
        assertThat(notice).hasMessage("자격을 확인해 금액을 다시 계산했습니다. 본인부담은 10,000원이고 받을 금액은 " + Money.of(remain)
                + "입니다. 금액을 확인한 뒤 다시 수납해 주세요.");
        assertThat(notice.getHttpStatus()).isEqualTo(409);
        assertThat(notice.getAmounts()).isEqualTo(Map.of("paymentStatus", status, "paymentTotalAmount", 50_000L,
                "paymentSelfPay", 10_000L, "paymentCurrentMoney", received, "paymentRemainMoney", remain));
    }

    @Test
    @DisplayName("자격을 다시 물어도 확인되지 않으면 금액을 알리지 않고 까닭을 말하며 막는다")
    void unknownQualificationStaysBlocked() {
        // given
        found(wait(PaymentStatus.UNPAID, RecalculationIssueStatus.PENDING, 0, 0));

        // when & then
        assertRefused("자격 정보를 확인하지 못해 아직 수납할 수 없습니다. 잠시 뒤 다시 시도해 주세요.");
        verify(recalculation).recalculate(5L);
    }

    @Test
    @DisplayName("자격은 있지만 종류를 알 수 없어 막히면 잠시 뒤 다시 시도하라고 하지 않고 막힌 까닭을 그대로 말한다")
    void unknownTypeTellsReasonInsteadOfRetry() {
        // given
        String reason = new QualificationTypeException("건강보험", null, "일반과 의원과 약국").getMessage();
        found(wait(PaymentStatus.UNPAID, RecalculationIssueStatus.PENDING, 0, 0));
        when(recalculation.recalculate(5L)).thenReturn(Optional.of(reason));

        // when & then
        assertRefused(reason);
        assertThat(reason).contains("종류가 비어 있어", "다시 시도해도 풀리지 않습니다", "시스템 관리자에게").doesNotContain("잠시 뒤");
    }

    @ParameterizedTest(name = "{0} 확인 기록 {1}")
    @CsvSource({"UNPAID, RESOLVED", "PARTIAL, RESOLVED", "PAID, RESOLVED", "PAID, PENDING"})
    @DisplayName("자격이 이미 확인됐거나 완납된 수납은 자격을 다시 묻지 않고 넘겨 금액 비교나 이미 처리됐다는 답을 받게 한다")
    void decidedOrPaidPaymentPassesWithoutLookup(PaymentStatus status, RecalculationIssueStatus lookup) {
        // given
        found(wait(status, lookup, 0, 10_000));

        // when & then
        assertPasses();
    }

    @Test
    @DisplayName("다른 병원 수납은 자격을 묻거나 금액을 알리지 않고 넘겨 찾을 수 없다는 답을 받게 한다")
    void paymentOfAnotherHospitalPassesWithoutLookup() {
        // given
        found(wait(PaymentStatus.UNPAID, RecalculationIssueStatus.PENDING, 0, 0));
        TenantContext.setTenantId("T002");

        // when & then
        assertPasses();
    }

    @ParameterizedTest(name = "{0} 확인 기록 {1}")
    @CsvSource({"REFUNDED, RESOLVED", "REFUNDED, PENDING", "CANCELLED, RESOLVED", "CANCELLED, PENDING"})
    @DisplayName("취소되거나 환불된 수납은 자격을 다시 묻지 않고 바로 거절한다")
    void closedPaymentIsRefusedWithoutLookup(PaymentStatus status, RecalculationIssueStatus lookup) {
        // given
        found(wait(status, lookup, 0, 0));

        // when & then
        assertRefused("취소되거나 환불된 결제는 수납할 수 없습니다.");
        verifyNoInteractions(recalculation);
    }

    private static QualificationWait wait(PaymentStatus status, RecalculationIssueStatus lookup, long received, long remain) {
        QualificationWait wait = mock();
        when(wait.getInstitutionCode()).thenReturn("T001");
        when(wait.getTreatmentId()).thenReturn(5L);
        when(wait.getStatus()).thenReturn(lookup);
        when(wait.getPaymentStatus()).thenReturn(status);
        when(wait.getTotalAmount()).thenReturn(Money.of(50_000L));
        when(wait.getSelfPay()).thenReturn(Money.of(10_000L));
        when(wait.getCurrentMoney()).thenReturn(Money.of(received));
        when(wait.getRemainMoney()).thenReturn(Money.of(remain));
        return wait;
    }

    private void found(QualificationWait wait) {
        when(issues.findQualificationWait(3L)).thenReturn(Optional.of(wait));
    }

    private void assertPasses() {
        assertThatCode(() -> gate.requireDecidedBasis(3L)).doesNotThrowAnyException();
        verifyNoInteractions(recalculation);
    }

    private void assertRefused(String message) {
        assertThatThrownBy(() -> gate.requireDecidedBasis(3L)).isInstanceOf(BusinessException.class).hasMessage(message);
    }
}
