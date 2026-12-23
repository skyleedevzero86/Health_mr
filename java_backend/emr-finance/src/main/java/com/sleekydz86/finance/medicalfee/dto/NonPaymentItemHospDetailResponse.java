package com.sleekydz86.finance.medicalfee.dto;

import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import java.time.LocalDate;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NonPaymentItemHospDetailResponse {
    private String ykiho;
    private String yadmNm;
    private String clCd;
    private String clCdNm;
    private String sidoCd;
    private String sidoCdNm;
    private String sgguCd;
    private String sgguCdNm;
    private String urlAddr;
    private Long sno;
    private String npayCd;
    private String npayKorNm;
    private String yadmNpayCdNm;
    @JsonSerialize(using = LocalDateSerializer.class)
    @JsonDeserialize(using = LocalDateDeserializer.class)
    private LocalDate adtFrDd;
    @JsonSerialize(using = LocalDateSerializer.class)
    @JsonDeserialize(using = LocalDateDeserializer.class)
    private LocalDate adtEndDd;
    private Long curAmt;
}

