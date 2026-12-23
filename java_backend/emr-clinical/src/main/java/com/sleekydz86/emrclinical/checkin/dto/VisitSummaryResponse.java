package com.sleekydz86.emrclinical.checkin.dto;

public record VisitSummaryResponse(long checkIns, long waitingDoctor, long completed, long cancelled,
                                   long reservations) {
}
