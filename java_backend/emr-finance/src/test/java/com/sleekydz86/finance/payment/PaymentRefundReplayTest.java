package com.sleekydz86.finance.payment;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.entity.PaymentTransactionEntity;
import com.sleekydz86.finance.payment.entity.PaymentTransactionType;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.repository.PaymentTransactionRepository;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentValidationService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRefundReplayTest {

    private static final String KEY = "refund-key-0001";

    private PaymentTransactionRepository transactionRepository;
    private PaymentEntity payment;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        PaymentRepository paymentRepository = mock(PaymentRepository.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        payment = PaymentEntity.builder()
                .paymentId(3L)
                .treatmentEntity(mock(TreatmentEntity.class))
                .paymentStatus(PaymentStatus.PAID)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(3000L))
                .paymentCurrentMoney(Money.of(5000L))
                .paymentRemainMoney(Money.zero())
                .build();
        when(paymentRepository.findByIdAndInttCdForUpdate(3L, "T001")).thenReturn(Optional.of(payment));
        service = new PaymentService(paymentRepository, null, null, null, new PaymentValidationService(),
                mock(EventPublisher.class), null, null, mock(AuditService.class), transactionRepository, mock(PaymentRecalculationIssueService.class));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("같은 요청 번호의 환불은 다시 처리하지 않는다")
    void sameRequestKeyDoesNotRefundTwice() {
        // given
        PaymentTransactionEntity stored = PaymentTransactionEntity.builder()
                .paymentId(3L).type(PaymentTransactionType.REFUND).amount(1000L)
                .method(PaymentMethod.CASH).requestKey(KEY).build();
        when(transactionRepository.findByPaymentIdAndRequestKey(3L, KEY)).thenReturn(Optional.of(stored));

        // when
        service.refundPayment(3L, new PaymentRefundRequest(1000L, PaymentMethod.CASH), KEY);

        // then
        assertThat(payment.getPaymentCurrentMoneyValue()).isEqualTo(5000L);
        verify(transactionRepository, never()).save(any());
        assertThatThrownBy(() -> service.refundPayment(3L, new PaymentRefundRequest(2000L, PaymentMethod.CASH), KEY))
                .isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("요청 번호가 없거나 남은 초과액을 넘는 환불은 거부한다")
    void missingKeyOrOverRefundIsRejected() {
        // given
        PaymentRefundRequest tooMuch = new PaymentRefundRequest(2001L, PaymentMethod.CASH);

        // when
        // then
        assertThatThrownBy(() -> service.refundPayment(3L, tooMuch, null)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.refundPayment(3L, tooMuch, KEY)).isInstanceOf(ValidationException.class);
        assertThat(payment.getPaymentCurrentMoneyValue()).isEqualTo(5000L);
        verify(transactionRepository, never()).save(any());
    }
}
