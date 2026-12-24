package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class DoctorLeaves {

    private final ObjectProvider<DoctorLeaveSource> sources;
    private final ReservationRepository reservationRepository;

    public Set<Long> onLeave(Collection<LocalDateTime> times) {
        DoctorLeaveSource source = sources.getIfAvailable();
        if (source == null || times.isEmpty()) {
            return Set.of();
        }
        return doctorsAway(source.periods(TenantContext.requireTenantId(), Collections.min(times), Collections.max(times)), times);
    }

    public boolean lockAndCheck(Long doctorId, Collection<LocalDateTime> times) {
        return lockAndCheck(Set.of(doctorId), times);
    }

    public boolean lockAndCheck(Set<Long> doctorIds, Collection<LocalDateTime> times) {
        return !lockAndFind(doctorIds, times).isEmpty();
    }

    public Set<Long> lockAndFind(Set<Long> doctorIds, Collection<LocalDateTime> times) {
        DoctorLeaveSource source = sources.getIfAvailable();
        return source == null ? Set.of() : doctorsAway(source.lockedPeriods(TenantContext.requireTenantId(), doctorIds,
                Collections.min(times), Collections.max(times)), times);
    }

    public List<LeavePeriod> periods(Collection<LocalDateTime> times) {
        DoctorLeaveSource source = sources.getIfAvailable();
        return source == null || times.isEmpty() ? List.of()
                : source.periods(TenantContext.requireTenantId(), Collections.min(times), Collections.max(times));
    }

    public List<LocalDateTime> visitTimes(Long reservationId) {
        LocalDateTime now = LocalDateTime.now();
        if (reservationId == null) {
            return List.of(now);
        }
        return reservationRepository.findByIdAndInttCd(reservationId, TenantContext.requireTenantId())
                .map(reservation -> visitTimes(reservation, now))
                .orElse(List.of(now));
    }

    public static List<LocalDateTime> visitTimes(ReservationEntity reservation, LocalDateTime now) {
        return reservation.getReservationDate().toLocalDate().equals(LocalDate.now())
                ? List.of(now, reservation.getReservationDate())
                : List.of(now);
    }

    public Set<Long> conflicting(Collection<ReservationEntity> reservations) {
        DoctorLeaveSource source = sources.getIfAvailable();
        List<ReservationEntity> open = reservations.stream()
                .filter(reservation -> reservation.getUserEntity() != null)
                .filter(reservation -> reservation.getReservationStatus() == ReservationStatus.PENDING
                        || reservation.getReservationStatus() == ReservationStatus.CONFIRMED)
                .toList();
        if (source == null || open.isEmpty()) {
            return Set.of();
        }
        List<LocalDateTime> times = open.stream().map(ReservationEntity::getReservationDate).toList();
        List<LeavePeriod> periods = source.periods(TenantContext.requireTenantId(), Collections.min(times), Collections.max(times));
        return open.stream()
                .filter(reservation -> periods.stream().anyMatch(period ->
                        Objects.equals(period.doctorId(), reservation.getUserEntity().getId())
                                && period.covers(reservation.getReservationDate())))
                .map(ReservationEntity::getReservationId)
                .collect(Collectors.toSet());
    }

    private static Set<Long> doctorsAway(List<LeavePeriod> periods, Collection<LocalDateTime> times) {
        return periods.stream()
                .filter(period -> times.stream().anyMatch(period::covers))
                .map(LeavePeriod::doctorId)
                .collect(Collectors.toSet());
    }
}
