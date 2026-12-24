package com.sleekydz86.emrclinical.checkin.service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface DoctorLeaveSource {

    List<LeavePeriod> periods(String institution, LocalDateTime from, LocalDateTime to);

    List<LeavePeriod> lockedPeriods(String institution, Collection<Long> doctorIds, LocalDateTime from, LocalDateTime to);
}
