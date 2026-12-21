package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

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
    void 일별_기간_미수_통계는_현재_기관_결제만_쓴다() {
        when(paymentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());
        when(paymentRepository.findByStatusAndInttCd(any(PaymentStatus.class), eq("T001"))).thenReturn(new java.util.ArrayList<>());

        service.getDailyStatistics(LocalDate.now());
        service.getPeriodStatistics(LocalDate.now().minusDays(3), LocalDate.now());
        service.getUnpaidStatistics();

        verify(paymentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(paymentRepository, org.mockito.Mockito.times(2)).findByStatusAndInttCd(any(PaymentStatus.class), eq("T001"));
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
        verify(paymentRepository, never()).findByPaymentStatus(any(PaymentStatus.class));
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_저장소를_부르지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getDailyStatistics(LocalDate.now()));
        assertThrows(ForbiddenException.class, () -> service.getUnpaidStatistics());
        verify(paymentRepository, never()).findByPaymentDateBetween(any(), any());
    }
}
