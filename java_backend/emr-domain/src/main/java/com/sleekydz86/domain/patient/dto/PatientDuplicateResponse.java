package com.sleekydz86.domain.patient.dto;

public record PatientDuplicateResponse(Long patientNo, String patientName, boolean sameName, boolean sameBirth,
                                       boolean samePhone) {
}
