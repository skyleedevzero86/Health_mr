package com.sleekydz86.care.visitconfirmation.dto;

import com.sleekydz86.care.visitconfirmation.entity.VisitConfirmationEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record VisitConfirmationResponse(
        @Schema(description = "진료확인서 번호") Long confirmationId,
        @Schema(description = "환자 번호") Long patientNo,
        @Schema(description = "확인하는 담당 의사 번호") Long doctorId,
        @Schema(description = "확인할 진료의 시작일") LocalDate visitFrom,
        @Schema(description = "확인할 진료의 종료일") LocalDate visitTo,
        @Schema(description = "용도") String purpose,
        @Schema(description = "수정 번호") int revision,
        @Schema(description = "작성한 시각") LocalDateTime createdAt,
        @Schema(description = "마지막으로 고친 시각") LocalDateTime updatedAt
) {

    public static VisitConfirmationResponse from(VisitConfirmationEntity confirmation) {
        return new VisitConfirmationResponse(confirmation.getConfirmationId(), confirmation.getPatientNo(),
                confirmation.getDoctorId(), confirmation.getVisitFrom(), confirmation.getVisitTo(), confirmation.getPurpose(),
                confirmation.getRevision(), confirmation.getCreatedAt(), confirmation.getUpdatedAt());
    }
}
