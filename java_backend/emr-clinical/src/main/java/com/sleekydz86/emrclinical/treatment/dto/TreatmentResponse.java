package com.sleekydz86.emrclinical.treatment.dto;

import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import lombok.Builder;
import lombok.Getter;
import java.time.LocalDateTime;

@Getter
@Builder
public class TreatmentResponse {

    private Long treatmentId;
    private Long patientNo;
    private String patientName;
    private Long doctorId;
    private String doctorName;
    private Long departmentId;
    private String departmentName;
    private Long checkInId;
    private TreatmentType treatmentType;
    private TreatmentStatus treatmentStatus;
    private LocalDateTime treatmentDate;
    private LocalDateTime treatmentStartTime;
    private LocalDateTime treatmentEndTime;
    private String treatmentComment;
    private String cancelReason;
    private LocalDateTime createdDate;
    private LocalDateTime lastModifiedDate;

    public static TreatmentResponse from(TreatmentEntity entity) {
        PatientEntity patient = entity.getPatientEntity();
        if (patient == null && entity.getCheckInEntity() != null) {
            patient = entity.getCheckInEntity().getPatientEntity();
        }
        return TreatmentResponse.builder()
                .treatmentId(entity.getTreatmentId())
                .patientNo(patient != null ? patient.getPatientNoValue() : null)
                .patientName(patient != null ? patient.getPatientName() : null)
                .doctorId(entity.getTreatmentDoc().getId())
                .doctorName(entity.getTreatmentDoc().getName())
                .departmentId(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getId() : null)
                .departmentName(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getName() : null)
                .checkInId(entity.getCheckInEntity() != null ? entity.getCheckInEntity().getCheckInId() : null)
                .treatmentType(entity.getTreatmentType())
                .treatmentStatus(entity.getTreatmentStatus())
                .treatmentDate(entity.getTreatmentDate())
                .treatmentStartTime(entity.getTreatmentStartTime())
                .treatmentEndTime(entity.getTreatmentEndTime())
                .treatmentComment(entity.getTreatmentComment())
                .cancelReason(entity.getCancelReason())
                .createdDate(entity.getCreatedDate())
                .lastModifiedDate(entity.getLastModifiedDate())
                .build();
    }
}

