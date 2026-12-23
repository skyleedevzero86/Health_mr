package com.sleekydz86.emrclinical.checkin.service;

import java.util.List;

public interface AvailableDoctorSource {
    List<Long> availableDoctorIds(String institution, Long departmentId);

    boolean isOnDuty(String institution, Long userId);
}
