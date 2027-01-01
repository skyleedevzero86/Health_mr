package com.sleekydz86.emrclinical.treatment.dto;

import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;

import java.time.LocalDateTime;

public record TreatmentExportRow(Long treatmentId, Long patientNo, String patientName, String doctorName,
                                 LocalDateTime treatmentDate, TreatmentStatus status, TreatmentType type,
                                 String departmentName) {
}
