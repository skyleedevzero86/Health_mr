package com.sleekydz86.fhir.hl7v2;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record Hl7v2AdtData(
        String controlId,
        String eventType,
        String sendingApplication,
        String sendingFacility,
        LocalDateTime sentAt,
        String patientNo,
        String patientName,
        LocalDate birthDate,
        String gender,
        String patientClass,
        String location,
        String visitNumber) {
}
