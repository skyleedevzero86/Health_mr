package com.sleekydz86.support.examination.dto;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;


@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ExaminationUpdateRequest {

    private Long equipmentId;

    private String examinationName;

    private String examinationType;

    private String examinationConstraints;

    private String examinationLocation;

    @Pattern(regexp = "^\\s*|\\d{1,15}$", message = "가격은 숫자로 입력해 주세요.")
    private String examinationPrice;

    private Boolean clearEquipment;

    @Size(max = 30, message = "검사코드는 30자까지 입력할 수 있습니다.")
    private String examinationCode;

    @Size(max = 30, message = "결과 단위는 30자까지 입력할 수 있습니다.")
    private String resultUnit;

    @Size(max = 100, message = "참고치는 100자까지 입력할 수 있습니다.")
    private String referenceRange;
}
