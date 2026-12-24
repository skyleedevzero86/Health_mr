package com.sleekydz86.emrclinical.checkin.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record AssignmentResponse(Long checkInId, Long patientNo, String patientName, String departmentName,
                                 String doctorName, String status, boolean waiting, boolean canReject,
                                 boolean canReassign, List<History> history, LocalDate checkInDay,
                                 boolean doctorOnLeave) {

    public record History(String action, String doctorName, String actorName, String reason, LocalDateTime occurredAt) {
    }
}
