package com.sleekydz86.support.healthcheckup.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class HealthCheckupInstitutionPage {
    private List<HealthCheckupInstitutionResponse> content;
    private long totalElements;
}
