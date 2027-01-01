package com.sleekydz86.emrclinical.prescription.dto;

import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;

import java.time.LocalDateTime;

public record PrescriptionExportRow(Long prescriptionId, Long patientNo, String patientName, String doctorName,
                                    LocalDateTime prescriptionDate, PrescriptionStatus status, PrescriptionType type,
                                    String memo) {
}
