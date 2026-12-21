package com.sleekydz86.finance;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentValidationService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentInstitutionScopeTest {

    private PaymentRepository paymentRepository;
    private RedisTemplate<String, Object> redisTemplate;
    private PaymentService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        redisTemplate = mock(RedisTemplate.class);
        service = new PaymentService(paymentRepository, mock(TreatmentService.class), mock(PatientService.class),
                mock(PaymentCalculationService.class), new PaymentValidationService(), mock(EventPublisher.class),
                mock(PaymentNotificationService.class), redisTemplate, mock(AuditService.class));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 진료번호로_결제를_찾을_때_현재_기관_조건을_쓰고_다른_기관_결제는_404다() {
        when(paymentRepository.findByTreatmentIdAndInttCd(5L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.getPaymentByTreatmentId(5L));
        verify(paymentRepository, never()).findByTreatmentEntity_TreatmentId(any());
    }

    @Test
    void 상태별_기간별_오늘_목록은_현재_기관_조건을_넘긴다() {
        when(paymentRepository.findByStatusAndInttCd(eq(PaymentStatus.PAID), eq("T001"), any()))
                .thenReturn(new PageImpl<>(List.of()));
        when(paymentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        service.getPaymentsByStatus(PaymentStatus.PAID, PageRequest.of(0, 10));
        service.getPaymentsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        service.getTodayPayments();

        verify(paymentRepository).findByStatusAndInttCd(eq(PaymentStatus.PAID), eq("T001"), any());
        verify(paymentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(paymentRepository, never()).findByPaymentStatus(any(PaymentStatus.class), any());
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_목록과_진료번호_조회가_403이고_저장소를_부르지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getPaymentByTreatmentId(5L));
        assertThrows(ForbiddenException.class, () -> service.getTodayPayments());
        assertThrows(ForbiddenException.class, () -> service.getPaymentsByStatus(PaymentStatus.PAID, PageRequest.of(0, 10)));
        assertThrows(ForbiddenException.class,
                () -> service.readPaymentsForExport(1L, null, null, null, null));
        verify(paymentRepository, never()).findAll();
    }
}
