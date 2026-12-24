package com.sleekydz86.support.attendance.service;

import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.emrclinical.checkin.service.DoctorLeaveSource;
import com.sleekydz86.emrclinical.checkin.service.LeavePeriod;
import com.sleekydz86.support.attendance.entity.LeaveEntity;
import com.sleekydz86.support.attendance.repository.LeaveRepository;
import com.sleekydz86.support.recess.entity.RecessEntity;
import com.sleekydz86.support.recess.repository.RecessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class DoctorLeaveFinder implements DoctorLeaveSource {

    private final LeaveRepository leaveRepository;
    private final RecessRepository recessRepository;
    private final UserMembershipQuery memberships;

    @Override
    @Transactional(readOnly = true)
    public List<LeavePeriod> periods(String institution, LocalDateTime from, LocalDateTime to) {
        return merge(leaveRepository.findApprovedOfDoctors(institution, from.toLocalDate(), to.toLocalDate()),
                recessRepository.findOverlapping(institution, from, to));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<LeavePeriod> lockedPeriods(String institution, Collection<Long> doctorIds, LocalDateTime from, LocalDateTime to) {
        doctorIds.stream().sorted().forEach(doctorId -> lock(institution, doctorId));
        return doctorIds.stream()
                .flatMap(doctorId -> merge(
                        leaveRepository.findApprovedForShare(institution, doctorId, from.toLocalDate(), to.toLocalDate()),
                        recessRepository.findOverlappingForShare(institution, doctorId, from, to)).stream())
                .toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String institution, Long userId) {
        memberships.lockMembership(userId, institution);
    }

    public Set<Long> onLeave(String institution, LocalDateTime at) {
        return periods(institution, at, at).stream()
                .filter(period -> period.covers(at))
                .map(LeavePeriod::doctorId)
                .collect(Collectors.toSet());
    }

    private static List<LeavePeriod> merge(List<LeaveEntity> leaves, List<RecessEntity> recesses) {
        return Stream.concat(
                leaves.stream().map(leave -> new LeavePeriod(leave.getUserEntity().getId(),
                        leave.getStartDate().atStartOfDay(), leave.getEndDate().plusDays(1).atStartOfDay())),
                recesses.stream().map(recess -> new LeavePeriod(recess.getUserEntity().getId(),
                        recess.getRecessStart(), recess.getRecessEnd()))).toList();
    }
}
