package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.VisitSummaryResponse;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VisitSummaryService {

    private final CheckInRepository checkInRepository;
    private final ReservationRepository reservationRepository;

    public VisitSummaryResponse today() {
        String institution = TenantContext.requireTenantId();
        LocalDate day = LocalDate.now();
        List<CheckInEntity> checkIns = checkInRepository.findByDayAndInttCd(day, institution);
        long waiting = checkIns.stream()
                .filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.PENDING)
                .filter(checkIn -> checkIn.getUserEntity() == null || checkIn.getUserEntity().getRole() != RoleType.DOCTOR)
                .count();
        return new VisitSummaryResponse(
                checkIns.size(),
                waiting,
                checkIns.stream().filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.COMPLETED).count(),
                checkIns.stream().filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.CANCELLED).count(),
                reservationRepository.countByPeriodAndInttCd(day.atStartOfDay(), day.atTime(23, 59, 59), institution,
                        ReservationStatus.CANCELLED));
    }
}
