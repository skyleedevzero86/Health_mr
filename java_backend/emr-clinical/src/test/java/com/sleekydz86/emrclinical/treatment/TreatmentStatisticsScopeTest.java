package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.statistics.TreatmentStatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    @DisplayName("일별과 기간 통계는 현재 기관 진료만 센다")
    void dailyAndPeriodStatisticsCountOnlyCurrentInstitutionTreatments() {
        // given
        when(treatmentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        // when
        var daily = service.getDailyStatistics(LocalDate.now());
        service.getPeriodStatistics(LocalDate.now().minusDays(3), LocalDate.now());

        // then
        assertEquals(0L, daily.getTotalCount());
        verify(treatmentRepository, org.mockito.Mockito.atLeastOnce()).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
        verify(treatmentRepository, never()).countByDateRange(any(), any());
    }

    @Test
    @DisplayName("의사별 통계도 현재 기관 조건으로만 조회한다")
    void doctorStatisticsAreQueriedOnlyWithCurrentInstitutionCondition() {
        // given
        when(treatmentRepository.findListByDoctorIdAndInttCd(7L, "T001")).thenReturn(List.of());

        // when
        service.getDoctorStatistics(7L, LocalDate.now().minusDays(3), LocalDate.now());

        // then
        verify(treatmentRepository, org.mockito.Mockito.atLeastOnce()).findListByDoctorIdAndInttCd(7L, "T001");
        verify(treatmentRepository, never()).findByTreatmentDoc_Id(any(Long.class));
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 저장소를 부르지 않는다")
    void missingCurrentInstitutionIsForbiddenEvenForAdminAndSkipsRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException dailyThrown = assertThrows(ForbiddenException.class, () -> service.getDailyStatistics(LocalDate.now()));
        ForbiddenException doctorThrown = assertThrows(ForbiddenException.class, () -> service.getDoctorStatistics(7L, LocalDate.now(), LocalDate.now()));

        // then
        assertNotNull(dailyThrown);
        assertNotNull(doctorThrown);
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
    }
}
