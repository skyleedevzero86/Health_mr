package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.DepartmentVisitResponse;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;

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
                .filter(VisitSummaryService::waitingDoctor)
                .count();
        return new VisitSummaryResponse(
                checkIns.size(),
                waiting,
                checkIns.stream().filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.COMPLETED).count(),
                checkIns.stream().filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.CANCELLED).count(),
                reservationRepository.countByPeriodAndInttCd(day.atStartOfDay(), DayEnd.of(day), institution,
                        ReservationStatus.CANCELLED));
    }

    public List<DepartmentVisitResponse> todayByDepartment() {
        String institution = TenantContext.requireTenantId();
        LocalDate day = LocalDate.now();
        Map<String, List<CheckInEntity>> checkIns = checkInRepository.findByDayAndInttCd(day, institution).stream()
                .collect(Collectors.groupingBy(checkIn -> nameOf(
                        checkIn.getDepartmentEntity() == null ? null : checkIn.getDepartmentEntity().getName())));
        Map<String, Long> reservations = new HashMap<>();
        reservationRepository.countByDepartment(day.atStartOfDay(), DayEnd.of(day), institution,
                ReservationStatus.CANCELLED).forEach(row ->
                reservations.merge(nameOf(row.getDepartmentName()), row.getReservations(), Long::sum));
        TreeSet<String> names = new TreeSet<>(checkIns.keySet());
        names.addAll(reservations.keySet());
        return names.stream().map(name -> {
            List<CheckInEntity> visits = checkIns.getOrDefault(name, List.of());
            return new DepartmentVisitResponse(name, visits.size(),
                    visits.stream().filter(VisitSummaryService::waitingDoctor).count(),
                    visits.stream().filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.COMPLETED).count(),
                    reservations.getOrDefault(name, 0L));
        }).toList();
    }

    private static String nameOf(String departmentName) {
        return Objects.requireNonNullElse(departmentName, "진료과 없음");
    }

    private static boolean waitingDoctor(CheckInEntity checkIn) {
        return checkIn.getCheckInStatus() == CheckInStatus.PENDING
                && (checkIn.getUserEntity() == null || checkIn.getUserEntity().getRole() != RoleType.DOCTOR);
    }
}
