package com.sleekydz86.finance;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentValidationService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentUpdateAfterCommitTest {

    private PaymentRepository paymentRepository;
    private RedisTemplate<String, Object> redisTemplate;
    private PaymentService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        redisTemplate = mock(RedisTemplate.class);
        service = new PaymentService(
                paymentRepository,
                mock(TreatmentService.class),
                mock(PatientService.class),
                mock(PaymentCalculationService.class),
                new PaymentValidationService(),
                mock(EventPublisher.class),
                mock(PaymentNotificationService.class),
                redisTemplate,
                mock(AuditService.class),
                mock(com.sleekydz86.finance.payment.repository.PaymentTransactionRepository.class),
                mock(com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService.class));
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("결제 수정은 커밋 전에는 캐시를 지우지 않고 커밋 뒤에 지운다")
    void cacheIsInvalidatedOnlyAfterCommit() {
        // given
        PaymentEntity payment = openPayment();
        when(paymentRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(payment)).thenReturn(payment);

        // when
        PaymentResponse response = service.updatePayment(1L, new PaymentUpdateRequest(3000L, PaymentMethod.CARD, 10000L, 10000L));

        // then
        assertThat(response).isNotNull();
        verify(redisTemplate, never()).delete(anyString());
        commit();
        verify(redisTemplate).delete("payment:T001:1");
    }

    @Test
    @DisplayName("커밋 뒤 후속 처리가 실패해도 이미 만든 응답은 그대로 돌려준다")
    void afterCommitFailureDoesNotBreakResponse() {
        // given
        PaymentEntity payment = openPayment();
        when(paymentRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(payment)).thenReturn(payment);
        when(redisTemplate.delete(anyString())).thenThrow(new DataAccessResourceFailureException("redis down"));

        // when
        PaymentResponse response = service.updatePayment(1L, new PaymentUpdateRequest(3000L, PaymentMethod.CARD, 10000L, 10000L));
        commit();

        // then
        assertThat(response).isNotNull();
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
    }

    @Test
    @DisplayName("트랜잭션 동기화가 없으면 후속 처리를 바로 실행한다")
    void runsImmediatelyWithoutTransactionSynchronization() {
        // given
        TransactionSynchronizationManager.clearSynchronization();
        PaymentEntity payment = openPayment();
        when(paymentRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(payment)).thenReturn(payment);

        // when
        service.updatePayment(1L, new PaymentUpdateRequest(3000L, PaymentMethod.CARD, 10000L, 10000L));

        // then
        verify(redisTemplate).delete("payment:T001:1");
    }

    private void commit() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
    }

    private PaymentEntity openPayment() {
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(7L);
        PaymentEntity payment = PaymentEntity.builder()
                .treatmentEntity(treatment)
                .patientEntity(mock(PatientEntity.class))
                .paymentStatus(PaymentStatus.UNPAID)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(10000L))
                .paymentInsuranceMoney(Money.zero())
                .paymentCurrentMoney(Money.zero())
                .paymentAmount(Money.zero())
                .paymentRemainMoney(Money.of(10000L))
                .paymentMethod(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.now())
                .build();
        setId(payment, 1L);
        return payment;
    }

    private void setId(PaymentEntity payment, Long id) {
        org.springframework.test.util.ReflectionTestUtils.setField(payment, "paymentId", id);
    }
}
