package com.sleekydz86.fhir.patientchange;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "반영하지 않음 요청")
public record RejectPatientChangeRequest(
        @Schema(description = "반영하지 않는 사유")
        @NotBlank(message = "반영하지 않는 사유가 필요합니다.") @Size(max = 200, message = "사유는 200자 이하여야 합니다.") String reason) {
}
