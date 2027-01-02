package com.sleekydz86.finance.medicalfee.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class MedicalFeeUpdateRequest {

    private Long medicalTypeId;

    @Min(value = 1, message = "수량은 1 이상이어야 합니다.")
    private Integer quantity;

    private Long medicalFeeAmount;

    @Size(max = 200, message = "변경 사유는 200자까지 쓸 수 있습니다.")
    private String reason;

    public MedicalFeeUpdateRequest(Long medicalTypeId, Integer quantity, Long medicalFeeAmount) {
        this(medicalTypeId, quantity, medicalFeeAmount, null);
    }
}
