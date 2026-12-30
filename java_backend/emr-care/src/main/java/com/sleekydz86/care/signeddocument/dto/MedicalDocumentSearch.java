package com.sleekydz86.care.signeddocument.dto;

import java.time.LocalDate;

public record MedicalDocumentSearch(
        Long patientNo,
        String patientName,
        String doctorName,
        LocalDate issuedFrom,
        LocalDate issuedTo,
        Boolean signed,
        MedicalDocumentState state
) {
}
