package com.sleekydz86.emrclinical.treatment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record TreatmentWaitingResponse(
        Long treatmentId,
        String doctorName,
        String departmentName,
        String status,
        String statusLabel,
        String patientDisplayName,
        Integer waitingOrder,
        boolean called,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime calledAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime registeredAt
) {
}
