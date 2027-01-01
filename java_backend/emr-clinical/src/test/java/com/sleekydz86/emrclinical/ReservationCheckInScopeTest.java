package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.types.ReservationStatus;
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
class ReservationCheckInScopeTest {

    @Mock ReservationRepository reservationRepository;
    @Mock CheckInRepository checkInRepository;
    @Mock PatientService patientService;
    @InjectMocks ReservationService reservationService;
    @InjectMocks CheckInService checkInService;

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
    @DisplayName("예약 목록은 모두 현재 기관 조건을 쓴다")
    void reservationListsUseCurrentInstitutionScope() {
        // given
        when(reservationRepository.findByStatusAndInttCd(any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());
        when(reservationRepository.findAllByInttCd(any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        // when
        reservationService.getReservationsByStatus(ReservationStatus.PENDING, PageRequest.of(0, 10));
        reservationService.getAllReservations(PageRequest.of(0, 10));
        reservationService.getTodayReservations();
        reservationService.getReservationsByDateRange(LocalDate.now().minusDays(2), LocalDate.now());

        // then
        verify(reservationRepository).findByStatusAndInttCd(eq(ReservationStatus.PENDING), eq("T001"), any());
        verify(reservationRepository).findAllByInttCd(eq("T001"), any());
        verify(reservationRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(reservationRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
        verify(reservationRepository, never()).findByReservationStatus(any(), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    @DisplayName("환자별 예약은 환자의 기관을 먼저 확인하고 기관 조건으로 조회한다")
    void reservationsByPatientVerifyPatientInstitutionThenQueryWithInstitutionScope() {
        // given
        when(reservationRepository.findByPatientNoAndInttCd(any(), any(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        // when
        reservationService.getReservationsByPatientNo(100L, PageRequest.of(0, 10));

        // then
        verify(patientService).getPatientInInstitution(100L);
        verify(reservationRepository).findByPatientNoAndInttCd(eq(100L), eq("T001"), any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 예약 목록이 403이다")
    void reservationListIsForbiddenWithoutCurrentInstitutionEvenForAdmin() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> reservationService.getAllReservations(PageRequest.of(0, 10)));

        // then
        assertNotNull(thrown);
        verify(reservationRepository, never()).findAllByInttCd(any(), any());
    }

    @Test
    @DisplayName("접수 상세는 기관 조건으로만 찾고 다른 기관 접수는 404다")
    void checkInDetailIsFoundOnlyWithInstitutionScopeAndOtherInstitutionIsNotFound() {
        // given
        when(checkInRepository.findDetailByIdAndInttCd(9L, "T001")).thenReturn(Optional.empty());
        when(checkInRepository.findByCheckInIdAndInttCd(9L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> checkInService.getCheckInById(9L));

        // then
        assertNotNull(thrown);
        verify(checkInRepository, never()).findDetailById(any());
        verify(checkInRepository, never()).findByCheckInId(any());
    }

    @Test
    @DisplayName("접수 환자별 목록과 상태변경 잠금 조회도 기관 조건을 쓴다")
    void checkInsByPatientAndStatusChangeLockQueryUseInstitutionScope() {
        // given
        when(checkInRepository.findByCheckInIdAndInttCdForUpdate(9L, "T001")).thenReturn(Optional.empty());

        // when
        checkInService.getCheckInsByPatientNo(100L);
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> checkInService.completeCheckIn(9L));

        // then
        assertNotNull(thrown);
        verify(patientService).getPatientInInstitution(100L);
        verify(checkInRepository).findByPatientNoAndInttCd(100L, "T001");
    }
}
