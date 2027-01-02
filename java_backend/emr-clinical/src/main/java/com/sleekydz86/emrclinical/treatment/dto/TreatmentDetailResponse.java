package com.sleekydz86.emrclinical.treatment.dto;

import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import io.swagger.v3.oas.annotations.media.Schema;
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
    private String cancelReason;
    @Schema(description = "동시에 고치는 것을 막는 수정 번호이며 진료를 구별하는 번호가 아님. 의사가 아니면 비어 있음")
    private Integer revisionNo;
    private LocalDateTime createdDate;
    private LocalDateTime lastModifiedDate;

    public static TreatmentDetailResponse from(TreatmentEntity entity, boolean doctor) {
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
                .cancelReason(entity.getCancelReason())
                .revisionNo(doctor ? entity.getRevisionNo() : null)
                .createdDate(entity.getCreatedDate())
                .lastModifiedDate(entity.getLastModifiedDate())
                .build();
    }
}

