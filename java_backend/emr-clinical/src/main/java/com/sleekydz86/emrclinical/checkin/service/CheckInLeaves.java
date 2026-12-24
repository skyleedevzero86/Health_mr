package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class CheckInLeaves {

    private final DoctorLeaves doctorLeaves;
    private final ReservationRepository reservationRepository;
    private final TreatmentRepository treatmentRepository;

    public Set<Long> away(Collection<CheckInEntity> checkIns) {
        List<CheckInEntity> assigned = checkIns.stream()
                .filter(checkIn -> checkIn.getUserEntity() != null && checkIn.getUserEntity().getRole() == RoleType.DOCTOR)
                .filter(CheckInLeaves::awaitsDoctor)
                .toList();
        if (assigned.isEmpty()) {
            return Set.of();
        }
        Set<Long> begun = Set.copyOf(treatmentRepository.findCheckInIdsBeyondPending(
                assigned.stream().map(CheckInEntity::getCheckInId).toList()));
        LocalDateTime now = LocalDateTime.now();
        Map<Long, List<LocalDateTime>> reservedTimes = visitTimes(assigned, now);
        List<LocalDateTime> times = reservedTimes.values().stream().flatMap(List::stream).collect(Collectors.toList());
        times.add(now);
        List<LeavePeriod> periods = doctorLeaves.periods(times);
        return assigned.stream()
                .filter(checkIn -> !begun.contains(checkIn.getCheckInId()))
                .filter(checkIn -> periods.stream().anyMatch(period ->
                        Objects.equals(period.doctorId(), checkIn.getUserEntity().getId())
                                && timesOf(checkIn, reservedTimes, now).stream().anyMatch(period::covers)))
                .map(CheckInEntity::getCheckInId)
                .collect(Collectors.toSet());
    }

    static boolean awaitsDoctor(CheckInEntity checkIn) {
        return checkIn.getCheckInStatus() == CheckInStatus.PENDING
                || checkIn.getCheckInStatus() == CheckInStatus.COMPLETED
                && checkIn.getCheckinDay() != null && !checkIn.getCheckinDay().isBefore(LocalDate.now().minusDays(1));
    }

    private static List<LocalDateTime> timesOf(CheckInEntity checkIn, Map<Long, List<LocalDateTime>> reservedTimes, LocalDateTime now) {
        return checkIn.getReservationId() == null ? List.of(now)
                : reservedTimes.getOrDefault(checkIn.getReservationId(), List.of(now));
    }

    private Map<Long, List<LocalDateTime>> visitTimes(List<CheckInEntity> checkIns, LocalDateTime now) {
        List<Long> reservationIds = checkIns.stream().map(CheckInEntity::getReservationId).filter(Objects::nonNull).distinct().toList();
        return reservationIds.isEmpty() ? Map.of()
                : reservationRepository.findByIdsAndInttCd(reservationIds, TenantContext.requireTenantId()).stream()
                .collect(Collectors.toMap(ReservationEntity::getReservationId,
                        reservation -> DoctorLeaves.visitTimes(reservation, now)));
    }
}
