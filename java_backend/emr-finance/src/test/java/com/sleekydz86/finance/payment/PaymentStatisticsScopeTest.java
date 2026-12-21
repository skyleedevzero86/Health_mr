package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentStatisticsScopeTest {

    private PaymentRepository paymentRepository;
    private PaymentStatisticsService service;

    @BeforeEach
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        service = new PaymentStatisticsService(paymentRepository);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("일별 기간 미수 통계는 현재 기관 결제만 쓴다")
    void dailyPeriodAndUnpaidStatisticsUseOnlyCurrentTenantPayments() {
        // given
        when(paymentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());
        when(paymentRepository.findByStatusAndInttCd(any(PaymentStatus.class), eq("T001"))).thenReturn(new java.util.ArrayList<>());

        // when
        service.getDailyStatistics(LocalDate.now());
        service.getPeriodStatistics(LocalDate.now().minusDays(3), LocalDate.now());
        service.getUnpaidStatistics();

        // then
        verify(paymentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(paymentRepository, org.mockito.Mockito.times(2)).findByStatusAndInttCd(any(PaymentStatus.class), eq("T001"));
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
        verify(paymentRepository, never()).findByPaymentStatus(any(PaymentStatus.class));
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 저장소를 부르지 않는다")
    void throwsForbiddenForAdminWithoutCurrentTenantAndDoesNotCallRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException dailyThrown = assertThrows(ForbiddenException.class, () -> service.getDailyStatistics(LocalDate.now()));
        ForbiddenException unpaidThrown = assertThrows(ForbiddenException.class, () -> service.getUnpaidStatistics());

        // then
        assertNotNull(dailyThrown);
        assertNotNull(unpaidThrown);
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
    }
}
