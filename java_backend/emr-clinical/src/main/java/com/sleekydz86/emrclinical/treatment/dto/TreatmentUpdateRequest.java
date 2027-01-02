package com.sleekydz86.emrclinical.treatment.dto;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TreatmentUpdateRequest {

    @Size(max = 2000, message = "진료 코멘트는 최대 2000자까지 가능합니다.")
    private String comment;
    private Long departmentId;
    private Long doctorId;
    private Integer revisionNo;

    @Size(max = 200, message = "인계 사유는 최대 200자까지 가능합니다.")
    private String handoverReason;
}
