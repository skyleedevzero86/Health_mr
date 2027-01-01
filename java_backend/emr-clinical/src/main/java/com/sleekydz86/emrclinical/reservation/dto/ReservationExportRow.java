package com.sleekydz86.emrclinical.reservation.dto;

import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.emrclinical.types.ReservationStatus;

import java.time.LocalDateTime;

public record ReservationExportRow(Long reservationId, PatientNumber patientNo, String patientName,
                                   LocalDateTime reservationDate, ReservationStatus status, String staffName) {
}
