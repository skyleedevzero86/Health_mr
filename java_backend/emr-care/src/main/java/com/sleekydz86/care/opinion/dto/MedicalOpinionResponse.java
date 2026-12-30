package com.sleekydz86.care.opinion.dto;

import com.sleekydz86.care.opinion.entity.DiagnosisKind;
import com.sleekydz86.care.opinion.entity.MedicalOpinionEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record MedicalOpinionResponse(
        Long opinionId,
        Long treatmentId,
        Long patientNo,
        Long doctorId,
        String diagnosis,
        String content,
        DiagnosisKind diagnosisKind,
        LocalDate onsetDate,
        LocalDate admissionFrom,
        LocalDate admissionTo,
        LocalDate visitFrom,
        LocalDate visitTo,
        String deviceName,
        LocalDate deviceFrom,
        LocalDate deviceTo,
        String submitTo,
        String note,
        int revisionNo,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static MedicalOpinionResponse from(MedicalOpinionEntity opinion) {
        return new MedicalOpinionResponse(opinion.getOpinionId(), opinion.getTreatmentId(), opinion.getPatientNo(),
                opinion.getDoctorId(), opinion.getDiagnosis(), opinion.getContent(), opinion.getDiagnosisKind(),
                opinion.getOnsetDate(), opinion.getAdmissionFrom(), opinion.getAdmissionTo(), opinion.getVisitFrom(), opinion.getVisitTo(), opinion.getDeviceName(), opinion.getDeviceFrom(), opinion.getDeviceTo(), opinion.getSubmitTo(), opinion.getNote(),
                opinion.getRevisionNo(), opinion.getCreatedAt(), opinion.getUpdatedAt());
    }
}
