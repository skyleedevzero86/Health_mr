package com.sleekydz86.emrclinical.prescription;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrescriptionListScopeTest {

    @Mock PrescriptionRepository prescriptionRepository;
    @Mock PatientService patientService;
    @InjectMocks PrescriptionService prescriptionService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 진료번호와_기간과_오늘_조회는_현재_기관_조건을_쓴다() {
        when(prescriptionRepository.findByTreatmentIdAndInttCd(3L, "T001")).thenReturn(Optional.empty());
        when(prescriptionRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        assertThrows(NotFoundException.class, () -> prescriptionService.getPrescriptionByTreatmentId(3L));
        prescriptionService.getPrescriptionsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        prescriptionService.getTodayPrescriptions();

        verify(prescriptionRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(prescriptionRepository, never()).findByTreatmentEntity_TreatmentId(any());
        verify(prescriptionRepository, never()).findByPrescriptionDateBetween(any(), any());
    }

    @Test
    void 상태별과_전체_목록은_현재_기관_조건을_쓴다() {
        prescriptionService.getPrescriptionsByStatus(PrescriptionStatus.PRESCRIBED, PageRequest.of(0, 10));
        prescriptionService.getAllPrescriptions(PageRequest.of(0, 10));

        verify(prescriptionRepository).findByPrescriptionStatusAndInttCd(eq(PrescriptionStatus.PRESCRIBED), eq("T001"), any());
        verify(prescriptionRepository).findByInttCd(eq("T001"), any());
        verify(prescriptionRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void 현재_기관이_없으면_관리자도_목록이_403이고_저장소를_부르지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> prescriptionService.getAllPrescriptions(PageRequest.of(0, 10)));
        assertThrows(ForbiddenException.class, () -> prescriptionService.getTodayPrescriptions());
        assertThrows(ForbiddenException.class, () -> prescriptionService.getPrescriptionByTreatmentId(3L));
        verify(prescriptionRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }
}
