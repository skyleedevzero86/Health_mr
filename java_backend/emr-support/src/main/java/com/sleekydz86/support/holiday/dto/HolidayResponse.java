package com.sleekydz86.support.holiday.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class HolidayResponse {

    private Long id;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate holidayDate;
    private Boolean holidayNational;
    private String holidayReason;

    @Schema(description = "휴진하는 병원 이름. 공휴일은 모든 병원에 적용되므로 공통이라고 나온다. 병원을 알 수 없는 옛 휴진은 병원 미지정이라고 나오며 관리자에게만 보인다")
    private String institutionName;
}

