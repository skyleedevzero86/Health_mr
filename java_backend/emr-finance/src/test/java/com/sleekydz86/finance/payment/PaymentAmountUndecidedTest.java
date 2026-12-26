package com.sleekydz86.finance.payment;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.DailyPaymentStatistics;
import com.sleekydz86.finance.payment.dto.PeriodPaymentStatistics;
import com.sleekydz86.finance.payment.dto.UnpaidPaymentStatistics;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentBatchService;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PaymentAmountUndecidedTest {

    private final PaymentRepository payments = mock();

    @BeforeEach
    void enterHospital() {
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @ParameterizedTest(name = "{0} 본인부담 {1} 남은 금액 {2} 이면 {3}")
    @CsvSource({"UNPAID, , , true", "UNPAID, 10000, , true", "UNPAID, , 10000, true", "PARTIAL, 10000, , true",
            "UNPAID, 10000, 10000, false", "UNPAID, 0, 0, false", "PARTIAL, 10000, 7000, false",
            "PAID, , , false", "CANCELLED, , , false", "REFUNDED, , , false"})
    @DisplayName("받을 돈이 남은 수납 가운데 본인부담이나 남은 금액이 비어 있는 것만 금액 미확정이고 0원으로 정해진 수납은 아니다")
    void onlyOpenPaymentWithoutAmountIsUndecided(PaymentStatus status, Long selfPay, Long remain, boolean undecided) {
        // given
        PaymentEntity payment = payment(status, selfPay, remain);

        // when
        boolean shown = payment.isAmountUndecided();

        // then
        assertThat(shown).isEqualTo(undecided);
    }

    @Test
    @DisplayName("일별과 기간별과 미납 통계는 금액 미확정을 미수납과 일부 수납에서 빼고 따로 세며 상태별 건수와 더하면 전체 건수가 된다")
    void statisticsCountUndecidedApart() {
        // given
        List<PaymentEntity> all = List.of(payment(PaymentStatus.UNPAID, null, null), payment(PaymentStatus.UNPAID, null, null),
                payment(PaymentStatus.UNPAID, 10_000L, 10_000L), payment(PaymentStatus.PARTIAL, 10_000L, 7_000L),
                payment(PaymentStatus.PAID, 10_000L, 0L), payment(PaymentStatus.CANCELLED, null, null));
        when(payments.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(all);
        when(payments.findByStatusAndInttCd(PaymentStatus.UNPAID, "T001")).thenReturn(new ArrayList<>(all.subList(0, 3)));
        when(payments.findByStatusAndInttCd(PaymentStatus.PARTIAL, "T001")).thenReturn(List.of(all.get(3)));
        PaymentStatisticsService statistics = new PaymentStatisticsService(payments);

        // when
        DailyPaymentStatistics daily = statistics.getDailyStatistics(LocalDate.now());
        PeriodPaymentStatistics period = statistics.getPeriodStatistics(LocalDate.now(), LocalDate.now());
        UnpaidPaymentStatistics unpaid = statistics.getUnpaidStatistics();

        // then
        Map<PaymentStatus, Long> byStatus = Map.of(PaymentStatus.UNPAID, 1L, PaymentStatus.PARTIAL, 1L,
                PaymentStatus.PAID, 1L, PaymentStatus.CANCELLED, 1L);
        assertThat(daily.getStatusStatistics()).isEqualTo(byStatus);
        assertThat(period.getStatusStatistics()).isEqualTo(byStatus);
        assertThat(List.of(daily.getCount(), daily.getAmountUndecidedCount())).containsExactly(6L, 2L);
        assertThat(List.of(period.getCount(), period.getAmountUndecidedCount())).containsExactly(6L, 2L);
        assertThat(List.of(unpaid.getCount(), unpaid.getAmountUndecidedCount(), unpaid.getTotalUnpaidAmount())).containsExactly(2L, 2L, 17_000L);
    }

    @Test
    @DisplayName("매일 아침 미납 안내는 금액이 정해진 수납에만 보낸다")
    void dailyNoticeSkipsUndecidedPayment() {
        // given
        PaymentNotificationService notices = mock();
        PaymentEntity decided = payment(PaymentStatus.UNPAID, 10_000L, 10_000L);
        when(payments.findAll()).thenReturn(List.of(payment(PaymentStatus.UNPAID, null, null), decided));

        // when
        new PaymentBatchService(payments, notices).processUnpaidPatients();

        // then
        verify(notices).sendUnpaidNotification(decided);
        verifyNoMoreInteractions(notices);
    }

    private static PaymentEntity payment(PaymentStatus status, Long selfPay, Long remain) {
        return PaymentEntity.builder()
                .paymentStatus(status)
                .paymentTotalAmount(Money.of(50_000L))
                .paymentSelfPay(selfPay == null ? null : Money.of(selfPay))
                .paymentRemainMoney(remain == null ? null : Money.of(remain))
                .paymentDate(LocalDateTime.now().minusDays(5))
                .build();
    }
}
