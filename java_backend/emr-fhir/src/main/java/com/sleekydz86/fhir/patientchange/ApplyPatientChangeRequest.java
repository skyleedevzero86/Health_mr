package com.sleekydz86.fhir.patientchange;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "받은 이름 반영 요청")
public record ApplyPatientChangeRequest(
        @Schema(description = "화면에서 확인한 지금 이름. 그사이 바뀌었으면 409 로 거절함")
        @NotBlank(message = "확인한 지금 이름이 필요합니다.") @Size(max = 50, message = "이름은 50자 이하여야 합니다.") String currentName,
        @Schema(description = "생년월일이나 성별이 같다고 확인되지 않았지만 본인임을 확인함") boolean personConfirmed) {
}
