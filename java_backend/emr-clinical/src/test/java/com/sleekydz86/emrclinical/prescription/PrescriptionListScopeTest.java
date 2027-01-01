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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    @DisplayName("진료번호와 기간과 오늘 조회는 현재 기관 조건을 쓴다")
    void lookupByTreatmentIdPeriodAndTodayUsesCurrentInstitutionScope() {
        // given
        when(prescriptionRepository.findByTreatmentIdAndInttCd(3L, "T001")).thenReturn(Optional.empty());
        when(prescriptionRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> prescriptionService.getPrescriptionByTreatmentId(3L));
        prescriptionService.getPrescriptionsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        prescriptionService.getTodayPrescriptions();

        // then
        assertNotNull(thrown);
        verify(prescriptionRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(prescriptionRepository, never()).findByTreatmentEntity_TreatmentId(any());
        verify(prescriptionRepository, never()).findByPrescriptionDateBetween(any(), any());
    }

    @Test
    @DisplayName("상태별과 전체 목록은 현재 기관 조건을 쓴다")
    void listByStatusAndAllUsesCurrentInstitutionScope() {
        // given
        when(prescriptionRepository.findByPrescriptionStatusAndInttCd(any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());
        when(prescriptionRepository.findByInttCd(any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        // when
        prescriptionService.getPrescriptionsByStatus(PrescriptionStatus.PRESCRIBED, PageRequest.of(0, 10));
        prescriptionService.getAllPrescriptions(PageRequest.of(0, 10));

        // then
        verify(prescriptionRepository).findByPrescriptionStatusAndInttCd(eq(PrescriptionStatus.PRESCRIBED), eq("T001"), any());
        verify(prescriptionRepository).findByInttCd(eq("T001"), any());
        verify(prescriptionRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 목록이 403이고 저장소를 부르지 않는다")
    void listIsForbiddenWithoutCurrentInstitutionEvenForAdminAndSkipsRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException all = assertThrows(ForbiddenException.class, () -> prescriptionService.getAllPrescriptions(PageRequest.of(0, 10)));
        ForbiddenException today = assertThrows(ForbiddenException.class, () -> prescriptionService.getTodayPrescriptions());
        ForbiddenException byTreatment = assertThrows(ForbiddenException.class, () -> prescriptionService.getPrescriptionByTreatmentId(3L));

        // then
        assertNotNull(all);
        assertNotNull(today);
        assertNotNull(byTreatment);
        verify(prescriptionRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }
}
