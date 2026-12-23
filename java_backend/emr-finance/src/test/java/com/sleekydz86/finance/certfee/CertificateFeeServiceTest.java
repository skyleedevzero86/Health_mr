package com.sleekydz86.finance.certfee;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.finance.common.BusinessClock;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CertificateFeeServiceTest {

    private CertificateFeeRepository feeRepository;
    private PaymentRepository paymentRepository;
    private DiagnosisCertificateRepository certificateRepository;
    private FeeAmountProvider amountProvider;
    private FinancePermissionPolicy permissionPolicy;
    private AuditService auditService;
    private ApplicationEventPublisher eventPublisher;
    private CertificateFeeService service;
    private io.micrometer.core.instrument.simple.SimpleMeterRegistry meterRegistry;
    private CertificateFeeConflictMetrics conflictMetrics;
    private DiagnosisCertificateEntity certificate;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantId("T001");
        feeRepository = mock(CertificateFeeRepository.class);
        paymentRepository = mock(PaymentRepository.class);
        certificateRepository = mock(DiagnosisCertificateRepository.class);
        amountProvider = mock(FeeAmountProvider.class);
        permissionPolicy = mock(FinancePermissionPolicy.class);
        auditService = mock(AuditService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        BusinessClock clock = new BusinessClock(Clock.fixed(Instant.parse("2026-12-21T05:00:00Z"), ZoneId.of("UTC")),
                ZoneId.of("Asia/Seoul"));
        meterRegistry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        conflictMetrics = new CertificateFeeConflictMetrics(new org.springframework.beans.factory.support.StaticListableBeanFactory(
                java.util.Map.of("meterRegistry", meterRegistry)).getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));
        service = new CertificateFeeService(feeRepository, paymentRepository, new com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateQuery(certificateRepository), amountProvider, permissionPolicy,
                auditService, eventPublisher, clock, conflictMetrics);

        certificate = mock(DiagnosisCertificateEntity.class);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(100L);
        when(certificate.getPatient()).thenReturn(patient);
        when(certificate.getCertificateNumber()).thenReturn("T001-20261221-0001");
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.ISSUED);
        when(certificateRepository.findByIdAndInttCd(7L, "T001")).thenReturn(Optional.of(certificate));
        when(certificateRepository.findByIdAndInttCdForUpdate(7L, "T001")).thenReturn(Optional.of(certificate));
        when(amountProvider.amountFor("T001", "DIAGNOSIS"))
                .thenReturn(Optional.of(new FeeAmountProvider.FeeAmount(20000L, "DEFAULT:20000")));
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.empty());
        when(feeRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            CertificateFeeEntity fee = invocation.getArgument(0);
            ReflectionTestUtils.setField(fee, "feeId", 1L);
            return fee;
        });
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private CertificateFeeEntity existingFee(CertificateFeeStatus status, long version) {
        CertificateFeeEntity fee = CertificateFeeEntity.bill("T001", "DIAGNOSIS", 7L, "T001-20261221-0001", 100L,
                20000L, "DEFAULT:20000", 5L, java.time.LocalDateTime.of(2026, 12, 21, 14, 0));
        ReflectionTestUtils.setField(fee, "feeId", 1L);
        ReflectionTestUtils.setField(fee, "status", status);
        ReflectionTestUtils.setField(fee, "version", version);
        when(feeRepository.findByIdAndInttCd(1L, "T001")).thenReturn(Optional.of(fee));
        when(certificateRepository.findByIdAndInttCd(7L, "T001")).thenReturn(Optional.of(certificate));
        return fee;
    }

    @Test
    @DisplayName("청구하면 청구 당시 금액과 정책 버전이 기록되고 상태는 미납이다")
    void billRecordsAmountAndPolicySnapshot() {
        // given
        // when
        CertificateFeeEntity fee = service.bill(5L, 7L);

        // then
        assertThat(fee.getBilledAmount()).isEqualTo(20000L);
        assertThat(fee.getPolicyVersion()).isEqualTo("DEFAULT:20000");
        assertThat(fee.getStatus()).isEqualTo(CertificateFeeStatus.UNPAID);
        assertThat(fee.getInttCd()).isEqualTo("T001");
        verify(auditService).logAuditRequired(eq(5L), eq("CERT_FEE_BILL"), anyString(), anyString(), isNull(),
                anyString(), isNull(), isNull());
    }

    @Test
    @DisplayName("수수료 정책 금액이 나중에 바뀌어도 이미 청구된 금액은 그대로이다")
    void policyChangeDoesNotAlterExistingBilledAmount() {
        // given
        CertificateFeeEntity fee = service.bill(5L, 7L);
        when(amountProvider.amountFor("T001", "DIAGNOSIS"))
                .thenReturn(Optional.of(new FeeAmountProvider.FeeAmount(30000L, "DEFAULT:30000")));
        when(feeRepository.findByIdAndInttCd(1L, "T001")).thenReturn(Optional.of(fee));

        // when
        CertificateFeeEntity read = service.get(1L);

        // then
        assertThat(read.getBilledAmount()).isEqualTo(20000L);
        assertThat(read.getPolicyVersion()).isEqualTo("DEFAULT:20000");
        verify(amountProvider, times(1)).amountFor("T001", "DIAGNOSIS");
    }

    @Test
    @DisplayName("수수료 금액이 설정되지 않았으면 청구하지 않고 거절한다")
    void billWithoutConfiguredAmountIsRejected() {
        // given
        when(amountProvider.amountFor("T001", "DIAGNOSIS")).thenReturn(Optional.empty());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(feeRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("취소된 진단서에는 수수료를 청구할 수 없다")
    void billForRevokedCertificateIsRejected() {
        // given
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.REVOKED);

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(feeRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("다른 기관 진단서는 404이다")
    void billForOtherInstitutionCertificateIsNotFound() {
        // given
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(feeRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 모든 수수료 처리가 막힌다")
    void missingInstitutionBlocksBilling() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("이미 청구된 진단서를 다시 청구하면 409이다")
    void duplicateBillIsConflict() {
        // given
        CertificateFeeEntity existing = existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(existing));

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("동시 청구로 유일 제약에 걸려도 409이다")
    void concurrentBillIsConflict() {
        // given
        doThrow(new DataIntegrityViolationException("duplicate")).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("카드 결제는 승인 번호가 없으면 수납 완료가 되지 않는다")
    void cardPaymentWithoutApprovalNumberIsRejected() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CARD, " ", 20000L));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        verify(feeRepository, never()).markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(), anyString(), anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("현금 수납은 승인 번호 없이 처리되고 감사가 남는다")
    void cashPaymentSucceeds() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(feeRepository.markPaid(eq(1L), eq("T001"), eq(0L), eq(PaymentMethod.CASH), isNull(), isNull(), eq(20000L),
                eq("MANUAL_ENTRY"), eq("EXTERNAL_NOT_LINKED"), eq(5L), any()))
                .thenReturn(1);

        // when
        service.pay(5L, 1L, 0L, PaymentMethod.CASH, "ignored", 20000L);

        // then
        verify(feeRepository).markPaid(eq(1L), eq("T001"), eq(0L), eq(PaymentMethod.CASH), isNull(), isNull(), eq(20000L),
                eq("MANUAL_ENTRY"), eq("EXTERNAL_NOT_LINKED"), eq(5L), any());
        verify(auditService).logAuditRequired(eq(5L), eq("CERT_FEE_PAY"), anyString(), anyString(), isNull(),
                anyString(), isNull(), isNull());
    }

    @Test
    @DisplayName("오래된 버전으로 수납하면 409이다")
    void payWithStaleVersionIsConflict() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 3L);
        when(feeRepository.markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(), anyString(), anyString(), anyLong(), any())).thenReturn(0);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 1L, PaymentMethod.CASH, null, 20000L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("이미 수납된 수수료를 다시 수납하면 400이다")
    void payTwiceIsInvalid() {
        // given
        existingFee(CertificateFeeStatus.PAID, 1L);
        when(feeRepository.markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(), anyString(), anyString(), anyLong(), any())).thenReturn(0);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 1L, PaymentMethod.CASH, null, 20000L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("취소된 진단서의 수수료는 수납할 수 없다")
    void payForRevokedCertificateIsRejected() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.REVOKED);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CASH, null, 20000L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(feeRepository, never()).markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(), anyString(), anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("권한 체계 도입 전에는 수수료 면제가 막힌다")
    void waiveIsBlockedByDefault() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canWaiveFee(5L)).thenReturn(false);

        // when
        Throwable thrown = catchThrowable(() -> service.waive(5L, 1L, 0L, "사유"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(feeRepository, never()).close(anyLong(), anyString(), anyLong(), any(), any(), anyLong(), any(), anyString());
    }

    @Test
    @DisplayName("권한 체계 도입 전에는 수수료 환불이 막힌다")
    void refundIsBlockedByDefault() {
        // given
        existingFee(CertificateFeeStatus.PAID, 1L);
        when(permissionPolicy.canRefundFee(5L)).thenReturn(false);

        // when
        Throwable thrown = catchThrowable(() -> service.refund(5L, 1L, 1L, "사유"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("면제는 사유가 없으면 권한이 있어도 거절한다")
    void waiveRequiresReason() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canWaiveFee(5L)).thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.waive(5L, 1L, 0L, " "));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("권한이 있으면 면제되고 감사가 남지만 면제 이벤트는 내보내지 않는다")
    void waiveAllowedWhenPolicyGrants() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canWaiveFee(5L)).thenReturn(true);
        when(feeRepository.close(eq(1L), eq("T001"), eq(0L), any(), eq(CertificateFeeStatus.WAIVED), eq(5L), any(),
                eq("보호자 요청"))).thenReturn(1);

        // when
        service.waive(5L, 1L, 0L, "보호자 요청");

        // then
        verify(auditService).logAuditRequired(eq(5L), eq("CERT_FEE_WAIVE"), anyString(), anyString(), isNull(),
                anyString(), isNull(), isNull());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("미납 수수료를 취소하면 닫힘 이벤트가 나간다")
    void cancelPublishesClosedEvent() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canCancelFee(5L)).thenReturn(true);
        when(feeRepository.cancelUnpaid(eq(1L), eq("T001"), eq(0L), eq(5L), any(), eq("오청구"))).thenReturn(1);

        // when
        service.cancel(5L, 1L, 0L, "오청구");

        // then
        verify(eventPublisher).publishEvent(any(CertificateFeeClosedEvent.class));
    }

    @Test
    @DisplayName("권한이 있는 환불은 닫힘 이벤트를 내보낸다")
    void refundPublishesClosedEventWhenAllowed() {
        // given
        existingFee(CertificateFeeStatus.PAID, 1L);
        when(permissionPolicy.canRefundFee(5L)).thenReturn(true);
        when(feeRepository.close(eq(1L), eq("T001"), eq(1L), any(), eq(CertificateFeeStatus.REFUNDED), eq(5L), any(),
                eq("발급 취소"))).thenReturn(1);

        // when
        service.refund(5L, 1L, 1L, "발급 취소");

        // then
        verify(eventPublisher).publishEvent(any(CertificateFeeClosedEvent.class));
    }

    @Test
    @DisplayName("다른 기관 수수료는 조회도 수납도 404이다")
    void otherInstitutionFeeIsNotFound() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        TenantContext.setTenantId("T002");

        // when
        Throwable readThrown = catchThrowable(() -> service.get(1L));
        Throwable payThrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CASH, null, 20000L));

        // then
        assertThat(readThrown).isInstanceOf(NotFoundException.class);
        assertThat(payThrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("권한 체계 도입 전에는 수수료 취소가 막힌다")
    void cancelIsBlockedByDefault() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canCancelFee(5L)).thenReturn(false);

        // when
        Throwable thrown = catchThrowable(() -> service.cancel(5L, 1L, 0L, "오청구"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(feeRepository, never()).close(anyLong(), anyString(), anyLong(), any(), any(), anyLong(), any(), anyString());
    }

    @Test
    @DisplayName("수납 금액이 청구 금액과 다르면 수납되지 않는다")
    void paidAmountMustMatchBilledAmount() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CASH, null, 15000L));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        verify(feeRepository, never()).markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(),
                anyString(), anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("카드 수납은 직원 입력 기록이며 외부 결제 확인 안 됨으로 기록되고 승인 키에 기관 수단 번호 날짜가 들어간다")
    void cardPaymentIsRecordedAsManualEntryWithApprovalKey() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(feeRepository.markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(), anyString(),
                anyString(), anyLong(), any())).thenReturn(1);

        // when
        service.pay(5L, 1L, 0L, PaymentMethod.CARD, "A1234567", 20000L);

        // then
        verify(feeRepository).markPaid(eq(1L), eq("T001"), eq(0L), eq(PaymentMethod.CARD), eq("A1234567"),
                eq("T001:CARD:A1234567:2026-12-21"), eq(20000L), eq("MANUAL_ENTRY"), eq("EXTERNAL_NOT_LINKED"),
                eq(5L), any());
    }

    @Test
    @DisplayName("기존 의료비 결제에 같은 날 같은 수단의 같은 승인 번호가 있으면 수납되지 않는다")
    void approvalUsedInMedicalPaymentIsRejected() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(paymentRepository.existsApproval(eq("T001"), eq("A1234567"), eq(PaymentMethod.CARD), any(), any()))
                .thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CARD, "A1234567", 20000L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        verify(feeRepository, never()).markPaid(anyLong(), anyString(), anyLong(), any(), any(), any(), anyLong(),
                anyString(), anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("다른 수수료와 같은 승인 번호로 동시에 수납해 유일 제약에 걸리면 409이다")
    void duplicateApprovalAtDatabaseIsConflict() {
        // given
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        doThrow(new DataIntegrityViolationException("duplicate")).when(feeRepository).markPaid(anyLong(), anyString(),
                anyLong(), any(), any(), any(), anyLong(), anyString(), anyString(), anyLong(), any());

        // when
        Throwable thrown = catchThrowable(() -> service.pay(5L, 1L, 0L, PaymentMethod.CARD, "A1234567", 20000L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("진단서가 취소되면 미납은 취소하고 수납 완료분에는 환불 필요 표시만 남긴다")
    void certificateRevokedMarksRefundRequiredWithoutRefunding() {
        // given
        when(feeRepository.cancelUnpaidByCertificate(eq("T001"), eq("DIAGNOSIS"), eq(7L), isNull(), any(), anyString()))
                .thenReturn(0);

        // when
        service.handleCertificateRevoked("T001", 7L);

        // then
        verify(feeRepository).cancelUnpaidByCertificate(eq("T001"), eq("DIAGNOSIS"), eq(7L), isNull(), any(), anyString());
        verify(feeRepository).markRefundRequiredByCertificate(eq("T001"), eq("DIAGNOSIS"), eq(7L), any(), anyString());
        verify(feeRepository, never()).close(anyLong(), anyString(), anyLong(), any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("취소 이벤트가 누락되어도 대조 작업이 환불 필요 건을 표시한다")
    void reconcileMarksRefundRequiredForRevokedCertificates() {
        // given
        when(feeRepository.findPaidUnflaggedForRevoked("T001", "DIAGNOSIS",
                DiagnosisCertificateEntity.CertificateStatus.REVOKED)).thenReturn(java.util.List.of(11L, 12L));
        when(feeRepository.markRefundRequiredById(eq(11L), eq("T001"), any(), anyString())).thenReturn(1);
        when(feeRepository.markRefundRequiredById(eq(12L), eq("T001"), any(), anyString())).thenReturn(0);

        // when
        int marked = service.reconcileRefundRequired("T001");

        // then
        assertThat(marked).isEqualTo(1);
        verify(auditService, times(1)).logAuditRequired(eq(0L), eq("CERT_FEE_AUTO_REFUND_REQUIRED"), anyString(),
                eq("11"), isNull(), any(), isNull(), isNull());
    }

    @Test
    @DisplayName("취소된 청구가 있는 진단서는 새 청구를 만들 수 있고 기존 취소 기록은 그대로다")
    void rebillAfterCancelCreatesNewFee() {
        // given
        CertificateFeeEntity cancelled = existingFee(CertificateFeeStatus.CANCELLED, 1L);
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(cancelled));

        // when
        service.bill(5L, 7L);

        // then
        verify(feeRepository).saveAndFlush(any());
        verify(feeRepository, never()).delete(any());
        assertThat(cancelled.getStatus()).isEqualTo(CertificateFeeStatus.CANCELLED);
    }

    @Test
    @DisplayName("수납 완료나 환불 대기나 면제 상태의 청구가 있으면 재청구가 막힌다")
    void rebillIsBlockedForSettledOrRefundPendingFee() {
        // given
        CertificateFeeEntity paid = existingFee(CertificateFeeStatus.PAID, 1L);
        ReflectionTestUtils.setField(paid, "refundRequired", true);
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(paid));

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        verify(feeRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("새 청구는 유효한 청구 키를 가지고 취소하면 키가 비워지는 전용 갱신을 쓴다")
    void newFeeHasActiveKeyAndCancelUsesReleasingUpdate() {
        // given
        CertificateFeeEntity fresh = CertificateFeeEntity.bill("T001", "DIAGNOSIS", 7L, "N", 100L, 20000L, "P", 5L,
                java.time.LocalDateTime.of(2026, 12, 21, 14, 0));
        existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(permissionPolicy.canCancelFee(5L)).thenReturn(true);
        when(feeRepository.cancelUnpaid(eq(1L), eq("T001"), eq(0L), eq(5L), any(), eq("오청구"))).thenReturn(1);

        // when
        service.cancel(5L, 1L, 0L, "오청구");

        // then
        assertThat(ReflectionTestUtils.getField(fresh, "activeKey")).isEqualTo("T001:DIAGNOSIS:7");
        verify(feeRepository, never()).close(anyLong(), anyString(), anyLong(), any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("진단서 취소로 미납 청구가 자동 취소되면 시스템 처리자로 감사가 한 번 남고 차량번호나 승인번호는 없다")
    void autoCancelWritesSystemAuditOnlyWhenChanged() {
        // given
        CertificateFeeEntity unpaid = existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(feeRepository.findByCertificateForUpdate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(unpaid));
        when(feeRepository.cancelUnpaidByCertificate(eq("T001"), eq("DIAGNOSIS"), eq(7L), isNull(), any(), anyString()))
                .thenReturn(1, 0);

        // when
        service.handleCertificateRevoked("T001", 7L);
        service.handleCertificateRevoked("T001", 7L);

        // then
        verify(auditService, times(1)).logAuditRequired(eq(0L), eq("CERT_FEE_AUTO_CANCEL"), anyString(), eq("1"),
                isNull(), any(), isNull(), isNull());
    }

    @Test
    @DisplayName("환불 대기 목록은 현재 기관만 조회하고 기관이 없으면 막힌다")
    void refundPendingListIsScopedToInstitution() {
        // given
        when(feeRepository.findByInttCdAndStatusAndRefundRequiredTrueOrderByFeeIdAsc(eq("T001"),
                eq(CertificateFeeStatus.PAID), any())).thenReturn(org.springframework.data.domain.Page.empty());
        service.listRefundPending(0, 20);
        TenantContext.clear();

        // when
        Throwable thrown = catchThrowable(() -> service.listRefundPending(0, 20));

        // then
        verify(feeRepository).findByInttCdAndStatusAndRefundRequiredTrueOrderByFeeIdAsc(eq("T001"),
                eq(CertificateFeeStatus.PAID), any());
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("청구는 진단서를 쓰기 잠금으로만 읽고 공유 잠금 조회는 쓰지 않는다")
    void billReadsCertificateWithWriteLockOnly() {
        // given
        // when
        service.bill(5L, 7L);

        // then
        verify(certificateRepository).findByIdAndInttCdForUpdate(7L, "T001");
        verify(certificateRepository, never()).findByIdAndInttCdForShare(anyLong(), anyString());
    }

    @Test
    @DisplayName("저장 중 교착이 나면 원인을 보존한 충돌 응답으로 바꾸고 감사는 남기지 않는다")
    void billConvertsDeadlockToConflictWithCauseAndWritesNoAudit() {
        // given
        DeadlockLoserDataAccessException deadlock = new DeadlockLoserDataAccessException("Deadlock found", null);
        doThrow(deadlock).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(thrown.getCause()).isSameAs(deadlock);
        verify(auditService, never()).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                anyString(), any(), any());
    }

    @Test
    @DisplayName("저장 중 잠금을 얻지 못해도 원인을 보존한 충돌 응답으로 바꾸고 감사는 남기지 않는다")
    void billConvertsLockFailureToConflictWithCauseAndWritesNoAudit() {
        // given
        CannotAcquireLockException timeout = new CannotAcquireLockException("Lock wait timeout exceeded");
        doThrow(timeout).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(thrown.getCause()).isSameAs(timeout);
        verify(auditService, never()).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                anyString(), any(), any());
    }

    @Test
    @DisplayName("저장 중 유일 키 위반은 기존처럼 중복 청구 응답이다")
    void billKeepsDuplicateResponseForUniqueKeyViolation() {
        // given
        doThrow(new DataIntegrityViolationException("duplicate")).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(thrown.getMessage()).contains("이미 수수료가 청구된");
    }

    @Test
    @DisplayName("진단서 잠금 읽기에서 대기 초과가 나면 원인을 보존한 충돌 응답으로 바꾸고 저장과 감사는 하지 않으며 읽기 단계 대기 초과로 센다")
    void billConvertsReadStageLockWaitTimeoutToConflictAndCountsIt() {
        // given
        CannotAcquireLockException timeout = new CannotAcquireLockException("Lock wait timeout exceeded",
                new java.sql.SQLException("Lock wait timeout exceeded", "HY000", 1205));
        when(certificateRepository.findByIdAndInttCdForUpdate(7L, "T001")).thenThrow(timeout);

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(thrown.getCause()).isSameAs(timeout);
        verify(feeRepository, never()).saveAndFlush(any());
        verify(auditService, never()).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                anyString(), any(), any());
        assertThat(conflictMetrics.count("lock_wait_timeout", "read")).isEqualTo(1.0);
        assertThat(conflictMetrics.count("deadlock", "read")).isZero();
    }

    @Test
    @DisplayName("진단서 잠금 읽기에서 교착이 나면 교착으로 세고 대기 초과와 구분한다")
    void billCountsReadStageDeadlockSeparatelyFromTimeout() {
        // given
        when(certificateRepository.findByIdAndInttCdForUpdate(7L, "T001"))
                .thenThrow(new CannotAcquireLockException("Deadlock found", new java.sql.SQLException("Deadlock", "40001", 1213)));

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(conflictMetrics.count("deadlock", "read")).isEqualTo(1.0);
        assertThat(conflictMetrics.count("lock_wait_timeout", "read")).isZero();
    }

    @Test
    @DisplayName("저장 단계 교착은 쓰기 단계 교착으로 센다")
    void billCountsWriteStageDeadlock() {
        // given
        doThrow(new DeadlockLoserDataAccessException("Deadlock found", null)).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(conflictMetrics.count("deadlock", "write")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("이미 유효한 청구가 있으면 중복 청구로 세고 잠금 실패로는 세지 않는다")
    void billCountsActiveDuplicateSeparatelyFromLockFailure() {
        // given
        CertificateFeeEntity active = existingFee(CertificateFeeStatus.UNPAID, 0L);
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(active));

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(conflictMetrics.count("duplicate_active", "write")).isEqualTo(1.0);
        assertThat(conflictMetrics.count("deadlock", "write")).isZero();
        assertThat(conflictMetrics.count("lock_wait_timeout", "read")).isZero();
    }

    @Test
    @DisplayName("진단서 잠금 읽기의 예상하지 못한 예외는 충돌로 바꾸지 않는다")
    void billDoesNotConvertUnexpectedReadFailure() {
        // given
        IllegalStateException unexpected = new IllegalStateException("unexpected");
        when(certificateRepository.findByIdAndInttCdForUpdate(7L, "T001")).thenThrow(unexpected);

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isSameAs(unexpected);
    }

    @Test
    @DisplayName("잠금 실패가 아닌 데이터 접근 예외는 충돌로 바꾸지 않는다")
    void billDoesNotConvertNonLockDataAccessFailure() {
        // given
        org.springframework.dao.QueryTimeoutException other = new org.springframework.dao.QueryTimeoutException("query timeout");
        doThrow(other).when(feeRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.bill(5L, 7L));

        // then
        assertThat(thrown).isSameAs(other);
    }
}
