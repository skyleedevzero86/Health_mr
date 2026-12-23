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
public class NonPaymentItemStatisticsByTypeResponse {
    private String npayCd;
    private String npayKorNm;
    @JsonSerialize(using = LocalDateSerializer.class)
    @JsonDeserialize(using = LocalDateDeserializer.class)
    private LocalDate stdDate;
    
    private PriceStatistics all;
    private PriceStatistics usgh;
    private PriceStatistics gnhp;
    private PriceStatistics hosp;
    private PriceStatistics cmdc;
    private PriceStatistics dety;
    private PriceStatistics recu;
    
    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PriceStatistics {
        private Long minPrice;
        private Long maxPrice;
        private Long avgPrice;
        private Long middlePrice;
    }
}

