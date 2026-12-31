package com.sleekydz86.support.examination.dto;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ExaminationRegisterRequest {

    private Long equipmentId;

    private String equipmentName;

    @NotBlank(message = "검사명은 필수 값입니다.")
    private String examinationName;

    @NotBlank(message = "검사 유형은 필수 값입니다.")
    private String examinationType;

    private String examinationConstraints;

    @NotBlank(message = "검사 장소는 필수 값입니다.")
    private String examinationLocation;

    @NotBlank(message = "검사 가격은 필수 값입니다.")
    @Pattern(regexp = "^[0-9]{1,15}$", message = "검사 가격은 숫자만 입력할 수 있습니다.")
    private String examinationPrice;

    @Size(max = 30, message = "검사코드는 30자까지 입력할 수 있습니다.")
    private String examinationCode;

    @Size(max = 30, message = "결과 단위는 30자까지 입력할 수 있습니다.")
    private String resultUnit;

    @Size(max = 100, message = "참고치는 100자까지 입력할 수 있습니다.")
    private String referenceRange;
}
