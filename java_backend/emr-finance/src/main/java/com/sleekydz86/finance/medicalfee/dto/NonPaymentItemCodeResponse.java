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
public class NonPaymentItemCodeResponse {
    private String npayCd;
    private String npayKorNm;
    private String npayMdivCd;
    private String npayMdivCdNm;
    private String npaySdivCd;
    private String npaySdivCdNm;
    private String npayDtlDivCd;
    private String npayDtlDivCdNm;
    private String cmmtTxt;
    @JsonSerialize(using = LocalDateSerializer.class)
    @JsonDeserialize(using = LocalDateDeserializer.class)
    private LocalDate adtFrDd;
    @JsonSerialize(using = LocalDateSerializer.class)
    @JsonDeserialize(using = LocalDateDeserializer.class)
    private LocalDate adtEndDd;
}

