package com.sleekydz86.finance.payment;

import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.FeeBreakdown;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import com.sleekydz86.finance.payment.service.PaymentRecalculationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MedicalFeeRecalculationTest {

    private final PaymentCalculationService calculationService =
            mock(PaymentCalculationService.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    private final PaymentService paymentService = mock(PaymentService.class);
    private final PaymentRecalculationIssueService issueService = mock(PaymentRecalculationIssueService.class);
    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private PaymentRecalculationService recalculationService;

    @BeforeEach
    void setUp() {
        recalculationService = new PaymentRecalculationService(paymentRepository, calculationService,
                paymentService, issueService, mock(EntityManager.class));
        org.mockito.Mockito.doReturn(new FeeBreakdown(20000L, 0L, 0L, 0L)).when(calculationService).currentFees(9L);
    }

    private PaymentEntity paid(boolean withBasis) {
        PaymentEntity payment = PaymentEntity.builder()
                .paymentId(3L)
                .treatmentEntity(mock(TreatmentEntity.class))
                .patientEntity(mock(PatientEntity.class))
                .paymentStatus(PaymentStatus.PAID)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(2000L))
                .paymentCurrentMoney(Money.of(2000L))
                .paymentRemainMoney(Money.zero())
                .build();
        if (withBasis) {
            payment.recordCalculationBasis(0.2, 0L);
        }
        when(paymentRepository.findByTreatmentEntity_TreatmentId(9L)).thenReturn(Optional.of(payment));
        return payment;
    }

    @Test
    @DisplayName("완납 뒤 진료비가 늘면 저장한 기준으로 부족액이 생기고 자격은 다시 묻지 않는다")
    void increasedFeeUsesStoredBasis() {
        // given
        PaymentEntity payment = paid(true);

        // when
        recalculationService.recalculate(9L);

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
        assertThat(payment.getPaymentRemainMoneyValue()).isEqualTo(2000L);
        verify(calculationService, org.mockito.Mockito.never()).tryVerifiedRates(any());
        verify(paymentService).afterRecalculation(payment, false);
    }

    @Test
    @DisplayName("당시 기준이 없는 완납 건은 계산하지 않고 재처리 대상으로 남긴다")
    void unknownBasisIsRecordedWithoutCalculation() {
        // given
        PaymentEntity payment = paid(false);

        // when
        recalculationService.recalculate(9L);

        // then
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(payment.getPaymentSelfPayValue()).isEqualTo(2000L);
        verify(issueService).record(payment, RecalculationIssueReason.BASIS_UNKNOWN);
        verifyNoInteractions(paymentService);
    }

    @Test
    @DisplayName("처리 오류 기록이 자격 확인 대기 사유를 덮어쓰지 않는다")
    void processingFailureKeepsQualificationWait() {
        // given
        var issue = new com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity(
                "T001", 3L, 9L, RecalculationIssueReason.QUALIFICATION_FAILED);

        // when
        issue.fail(RecalculationIssueReason.PROCESSING_FAILED);

        // then
        assertThat(issue.getReason()).isEqualTo(RecalculationIssueReason.QUALIFICATION_FAILED);
        assertThat(issue.getFailureCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("금액이 늦게 정해진 뒤에 난 처리 오류도 자격을 늦게 확인한 수납이라는 사실을 지우지 않고 다시 계산할 대상으로 남긴다")
    void processingFailureAfterLateDecisionKeepsQualificationWait() {
        // given
        var issue = new com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity(
                "T001", 3L, 9L, RecalculationIssueReason.QUALIFICATION_FAILED);
        issue.resolve();

        // when
        issue.fail(RecalculationIssueReason.PROCESSING_FAILED);

        // then
        assertThat(issue.getReason()).isEqualTo(RecalculationIssueReason.QUALIFICATION_FAILED);
        assertThat(issue.getStatus()).isEqualTo(com.sleekydz86.finance.payment.entity.RecalculationIssueStatus.PENDING);
    }
}
