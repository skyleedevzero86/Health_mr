package com.sleekydz86.emrclinical.treatment.dto;

import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import lombok.Builder;
import lombok.Getter;
import java.time.LocalDateTime;

@Getter
@Builder
public class TreatmentDetailResponse {

    private Long treatmentId;
    private Long patientNo;
    private String patientName;
    private Long doctorId;
    private String doctorName;
    @Sensitive(type = Sensitive.MaskingType.EMAIL)
    private String doctorEmail;
    @Sensitive(type = Sensitive.MaskingType.PHONE)
    private String doctorTel;
    private Long departmentId;
    private String departmentName;
    private String departmentCode;
    private Long checkInId;
    private TreatmentType treatmentType;
    private TreatmentStatus treatmentStatus;
    private LocalDateTime treatmentDate;
    private LocalDateTime treatmentStartTime;
    private LocalDateTime treatmentEndTime;
    private String treatmentComment;
    private LocalDateTime createdDate;
    private LocalDateTime lastModifiedDate;

    public static TreatmentDetailResponse from(TreatmentEntity entity) {
        PatientEntity patient = entity.getPatientEntity();
        if (patient == null && entity.getCheckInEntity() != null) {
            patient = entity.getCheckInEntity().getPatientEntity();
        }
        return TreatmentDetailResponse.builder()
                .treatmentId(entity.getTreatmentId())
                .patientNo(patient != null ? patient.getPatientNoValue() : null)
                .patientName(patient != null ? patient.getPatientName() : null)
                .doctorId(entity.getTreatmentDoc().getId())
                .doctorName(entity.getTreatmentDoc().getName())
                .doctorEmail(entity.getTreatmentDoc().getEmailValue())
                .doctorTel(entity.getTreatmentDoc().getTelNumValue())
                .departmentId(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getId() : null)
                .departmentName(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getName() : null)
                .departmentCode(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getCode() : null)
                .checkInId(entity.getCheckInEntity() != null ? entity.getCheckInEntity().getCheckInId() : null)
                .treatmentType(entity.getTreatmentType())
                .treatmentStatus(entity.getTreatmentStatus())
                .treatmentDate(entity.getTreatmentDate())
                .treatmentStartTime(entity.getTreatmentStartTime())
                .treatmentEndTime(entity.getTreatmentEndTime())
                .treatmentComment(entity.getTreatmentComment())
                .createdDate(entity.getCreatedDate())
                .lastModifiedDate(entity.getLastModifiedDate())
                .build();
    }
}

