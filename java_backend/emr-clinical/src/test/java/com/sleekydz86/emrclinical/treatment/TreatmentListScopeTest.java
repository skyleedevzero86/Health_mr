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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    @DisplayName("유형별 상태별 전체 목록은 현재 기관 조건을 쓴다")
    void listByTypeStatusAndAllUseCurrentInstitutionCondition() {
        // given
        when(treatmentRepository.findByTreatmentTypeAndInttCd(any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());
        when(treatmentRepository.findByTreatmentStatusAndInttCd(any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());
        when(treatmentRepository.findByInttCd(any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        // when
        treatmentService.getTreatmentsByType(TreatmentType.OUTPATIENT, PageRequest.of(0, 10));
        treatmentService.getTreatmentsByStatus(TreatmentStatus.PENDING, PageRequest.of(0, 10));
        treatmentService.getAllTreatments(PageRequest.of(0, 10));

        // then
        verify(treatmentRepository).findByTreatmentTypeAndInttCd(eq(TreatmentType.OUTPATIENT), eq("T001"), any());
        verify(treatmentRepository).findByTreatmentStatusAndInttCd(eq(TreatmentStatus.PENDING), eq("T001"), any());
        verify(treatmentRepository).findByInttCd(eq("T001"), any());
        verify(treatmentRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    @DisplayName("기간별 오늘 접수번호 조회는 현재 기관 조건을 쓴다")
    void lookupByPeriodTodayAndCheckInIdUsesCurrentInstitutionCondition() {
        // given
        when(treatmentRepository.findByPeriodAndInttCd(any(), any(), eq("T001"))).thenReturn(List.of());
        when(treatmentRepository.findByCheckInIdAndInttCd(4L, "T001")).thenReturn(List.of());

        // when
        treatmentService.getTreatmentsByDateRange(LocalDate.now().minusDays(1), LocalDate.now());
        treatmentService.getTodayTreatments();
        com.sleekydz86.core.common.exception.custom.NotFoundException thrown =
                assertThrows(com.sleekydz86.core.common.exception.custom.NotFoundException.class,
                        () -> treatmentService.getTreatmentByCheckInId(4L));

        // then
        assertNotNull(thrown);
        verify(treatmentRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(treatmentRepository, never()).findByTreatmentDateBetween(any(), any());
        verify(treatmentRepository, never()).findByCheckInEntity_CheckInId(any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 목록이 403이고 저장소를 부르지 않는다")
    void missingCurrentInstitutionIsForbiddenEvenForAdminAndSkipsRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException allThrown = assertThrows(ForbiddenException.class, () -> treatmentService.getAllTreatments(PageRequest.of(0, 10)));
        ForbiddenException todayThrown = assertThrows(ForbiddenException.class, () -> treatmentService.getTodayTreatments());

        // then
        assertNotNull(allThrown);
        assertNotNull(todayThrown);
        verify(treatmentRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    @DisplayName("대기판과 호출 조회에 쓰는 잠금 조회는 행 잠금 주석이 붙은 메서드로 한정된다")
    void rowLockAnnotationIsLimitedToTheLockingLookupMethod() throws Exception {
        // given
        var forUpdate = TreatmentRepository.class.getMethod("findByIdAndInttCdForUpdate", Long.class, String.class);
        var waiting = TreatmentRepository.class.getMethod("findWaitingByInstitution",
                String.class, java.util.Collection.class, java.time.LocalDateTime.class, java.time.LocalDateTime.class);

        // when
        var forUpdateLock = forUpdate.getAnnotation(org.springframework.data.jpa.repository.Lock.class);
        var waitingLock = waiting.getAnnotation(org.springframework.data.jpa.repository.Lock.class);

        // then
        assertNotNull(forUpdateLock);
        assertNull(waitingLock);
    }
}
