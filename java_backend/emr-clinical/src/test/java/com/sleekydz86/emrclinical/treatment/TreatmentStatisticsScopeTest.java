package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.statistics.TreatmentStatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TreatmentStatisticsScopeTest {

    private TreatmentRepository treatmentRepository;
    private TreatmentStatisticsService service;

    @BeforeEach
    void setUp() {
        treatmentRepository = mock(TreatmentRepository.class);
        service = new TreatmentStatisticsService(treatmentRepository, null, null);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 일별과_기간_통계는_현재_기관_진료만_센다() {
        when(treatmentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        var daily = service.getDailyStatistics(LocalDate.now());
        service.getPeriodStatistics(LocalDate.now().minusDays(3), LocalDate.now());

        assertEquals(0L, daily.getTotalCount());
        verify(treatmentRepository, org.mockito.Mockito.atLeastOnce()).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
        verify(treatmentRepository, never()).countByDateRange(any(), any());
    }

    @Test
    void 의사별_통계도_현재_기관_조건으로만_조회한다() {
        when(treatmentRepository.findListByDoctorIdAndInttCd(7L, "T001")).thenReturn(List.of());

        service.getDoctorStatistics(7L, LocalDate.now().minusDays(3), LocalDate.now());

        verify(treatmentRepository, org.mockito.Mockito.atLeastOnce()).findListByDoctorIdAndInttCd(7L, "T001");
        verify(treatmentRepository, never()).findByTreatmentDoc_Id(any(Long.class));
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_저장소를_부르지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getDailyStatistics(LocalDate.now()));
        assertThrows(ForbiddenException.class, () -> service.getDoctorStatistics(7L, LocalDate.now(), LocalDate.now()));
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
    }
}
