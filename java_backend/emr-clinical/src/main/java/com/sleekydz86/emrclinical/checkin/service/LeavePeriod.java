package com.sleekydz86.emrclinical.checkin.service;

import java.time.LocalDateTime;

public record LeavePeriod(Long doctorId, LocalDateTime start, LocalDateTime end) {

    public boolean covers(LocalDateTime at) {
        return !at.isBefore(start) && at.isBefore(end);
    }
}
