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
    void 예약_목록은_모두_현재_기관_조건을_쓴다() {
        reservationService.getReservationsByStatus(ReservationStatus.PENDING, PageRequest.of(0, 10));
        reservationService.getAllReservations(PageRequest.of(0, 10));
        reservationService.getTodayReservations();
        reservationService.getReservationsByDateRange(LocalDate.now().minusDays(2), LocalDate.now());

        verify(reservationRepository).findByStatusAndInttCd(eq(ReservationStatus.PENDING), eq("T001"), any());
        verify(reservationRepository).findAllByInttCd(eq("T001"), any());
        verify(reservationRepository, org.mockito.Mockito.times(2)).findByPeriodAndInttCd(any(), any(), eq("T001"));
        verify(reservationRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
        verify(reservationRepository, never()).findByReservationStatus(any(), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void 환자별_예약은_환자의_기관을_먼저_확인하고_기관_조건으로_조회한다() {
        reservationService.getReservationsByPatientNo(100L, PageRequest.of(0, 10));

        verify(patientService).getPatientInInstitution(100L);
        verify(reservationRepository).findByPatientNoAndInttCd(eq(100L), eq("T001"), any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_예약_목록이_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> reservationService.getAllReservations(PageRequest.of(0, 10)));
        verify(reservationRepository, never()).findAllByInttCd(any(), any());
    }

    @Test
    void 접수_상세는_기관_조건으로만_찾고_다른_기관_접수는_404다() {
        when(checkInRepository.findDetailByIdAndInttCd(9L, "T001")).thenReturn(Optional.empty());
        when(checkInRepository.findByCheckInIdAndInttCd(9L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> checkInService.getCheckInById(9L));
        verify(checkInRepository, never()).findDetailById(any());
        verify(checkInRepository, never()).findByCheckInId(any());
    }

    @Test
    void 접수_환자별_목록과_상태변경_잠금_조회도_기관_조건을_쓴다() {
        checkInService.getCheckInsByPatientNo(100L);
        verify(patientService).getPatientInInstitution(100L);
        verify(checkInRepository).findByPatientNoAndInttCd(100L, "T001");

        when(checkInRepository.findByCheckInIdAndInttCdForUpdate(9L, "T001")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> checkInService.completeCheckIn(9L));
    }
}
