package com.sleekydz86.emrclinical.prescription.api.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DrugInfoApiResponse {

    @JsonProperty("response")
    private DrugInfoResponse response;

    @JsonCreator
    static DrugInfoApiResponse read(@JsonProperty("response") DrugInfoResponse wrapped,
            @JsonProperty("header") DrugInfoResponse.ResponseHeader header, @JsonProperty("body") DrugInfoResponse.ResponseBody body) {
        return new DrugInfoApiResponse(wrapped != null || header == null ? wrapped : new DrugInfoResponse(header, body));
    }
}
