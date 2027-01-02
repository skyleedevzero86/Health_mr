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
public class AdministrativeActionApiResponse {

    @JsonProperty("response")
    private AdministrativeActionResponse response;

    @JsonCreator
    static AdministrativeActionApiResponse read(@JsonProperty("response") AdministrativeActionResponse wrapped,
            @JsonProperty("header") AdministrativeActionResponse.ResponseHeader header, @JsonProperty("body") AdministrativeActionResponse.ResponseBody body) {
        return new AdministrativeActionApiResponse(wrapped != null || header == null ? wrapped : new AdministrativeActionResponse(header, body));
    }
}
