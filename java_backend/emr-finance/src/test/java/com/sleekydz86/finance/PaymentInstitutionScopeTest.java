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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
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
                mock(PaymentNotificationService.class), redisTemplate, mock(AuditService.class),
                mock(com.sleekydz86.finance.payment.repository.PaymentTransactionRepository.class),
                mock(com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService.class));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("진료번호로 결제를 찾을 때 현재 기관 조건을 쓰고 다른 기관 결제는 404다")
    void findingPaymentByTreatmentIdUsesCurrentTenantAndOtherTenantPaymentIsNotFound() {
        // given
        when(paymentRepository.findByTreatmentIdAndInttCd(5L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.getPaymentByTreatmentId(5L));

        // then
        assertNotNull(thrown);
        verify(paymentRepository, never()).findByTreatmentEntity_TreatmentId(any());
    }

    @Test
    @DisplayName("상태별 기간별 오늘 목록은 현재 기관 조건을 넘긴다")
    void statusPeriodAndTodayListsPassCurrentTenantCondition() {
        // given
        when(paymentRepository.findByStatusAndInttCd(eq(PaymentStatus.PAID), eq("T001"), any()))
                .thenReturn(new PageImpl<>(List.of()));
        when(paymentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        // when
        service.getPaymentsByStatus(PaymentStatus.PAID, PageRequest.of(0, 10));
        service.getPaymentsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        service.getTodayPayments();

        // then
        verify(paymentRepository).findByStatusAndInttCd(eq(PaymentStatus.PAID), eq("T001"), any());
        verify(paymentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(paymentRepository, never()).findByPaymentStatus(any(PaymentStatus.class), any());
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 목록과 진료번호 조회가 403이고 저장소를 부르지 않는다")
    void throwsForbiddenForAdminWithoutCurrentTenantAndDoesNotCallRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException byTreatment = assertThrows(ForbiddenException.class, () -> service.getPaymentByTreatmentId(5L));
        ForbiddenException today = assertThrows(ForbiddenException.class, () -> service.getTodayPayments());
        ForbiddenException byStatus = assertThrows(ForbiddenException.class, () -> service.getPaymentsByStatus(PaymentStatus.PAID, PageRequest.of(0, 10)));
        ForbiddenException forExport = assertThrows(ForbiddenException.class,
                () -> service.exportPayments(1L, null, null, null, null, row -> { }));

        // then
        assertNotNull(byTreatment);
        assertNotNull(today);
        assertNotNull(byStatus);
        assertNotNull(forExport);
        verify(paymentRepository, never()).findAll();
    }
}
