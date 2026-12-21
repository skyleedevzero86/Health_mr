package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TreatmentListScopeTest {

    @Mock TreatmentRepository treatmentRepository;
    @Mock PatientService patientService;
    @InjectMocks TreatmentService treatmentService;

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
    void 유형별_상태별_전체_목록은_현재_기관_조건을_쓴다() {
        treatmentService.getTreatmentsByType(TreatmentType.OUTPATIENT, PageRequest.of(0, 10));
        treatmentService.getTreatmentsByStatus(TreatmentStatus.PENDING, PageRequest.of(0, 10));
        treatmentService.getAllTreatments(PageRequest.of(0, 10));

        verify(treatmentRepository).findByTreatmentTypeAndInttCd(eq(TreatmentType.OUTPATIENT), eq("T001"), any());
        verify(treatmentRepository).findByTreatmentStatusAndInttCd(eq(TreatmentStatus.PENDING), eq("T001"), any());
        verify(treatmentRepository).findByInttCd(eq("T001"), any());
        verify(treatmentRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void 기간별_오늘_접수번호_조회는_현재_기관_조건을_쓴다() {
        when(treatmentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());
        when(treatmentRepository.findByCheckInIdAndInttCd(4L, "T001")).thenReturn(List.of());

        treatmentService.getTreatmentsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        treatmentService.getTodayTreatments();
        assertThrows(com.sleekydz86.core.common.exception.custom.NotFoundException.class,
                () -> treatmentService.getTreatmentByCheckInId(4L));

        verify(treatmentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
        verify(treatmentRepository, never()).findByCheckInEntity_CheckInId(any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_목록이_403이고_저장소를_부르지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> treatmentService.getAllTreatments(PageRequest.of(0, 10)));
        assertThrows(ForbiddenException.class, () -> treatmentService.getTodayTreatments());
        verify(treatmentRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void 대기판과_호출_조회에_쓰는_잠금_조회는_행_잠금_주석이_붙은_메서드로_한정된다() throws Exception {
        var forUpdate = TreatmentRepository.class.getMethod("findByIdAndInttCdForUpdate", Long.class, String.class);
        var waiting = TreatmentRepository.class.getMethod("findWaitingByInstitution",
                String.class, java.util.Collection.class, java.time.LocalDateTime.class, java.time.LocalDateTime.class);

        org.junit.jupiter.api.Assertions.assertNotNull(
                forUpdate.getAnnotation(org.springframework.data.jpa.repository.Lock.class));
        org.junit.jupiter.api.Assertions.assertNull(
                waiting.getAnnotation(org.springframework.data.jpa.repository.Lock.class));
    }
}
