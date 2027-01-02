package com.sleekydz86.support.equipment.integration.dto;

import com.sleekydz86.support.equipment.integration.type.IntegrationProtocol;
import com.sleekydz86.support.equipment.integration.type.IntegrationType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EquipmentIntegrationRequest {

    @NotNull(message = "장비 ID는 필수 값입니다.")
    private Long equipmentId;

    @NotNull(message = "연동 타입은 필수 값입니다.")
    private IntegrationType integrationType;

    @NotNull(message = "연동 프로토콜은 필수 값입니다.")
    private IntegrationProtocol integrationProtocol;

    @Size(max = 500, message = "주소는 500자까지 입력할 수 있습니다.")
    private String hisEndpointUrl;

    @Size(max = 500, message = "주소는 500자까지 입력할 수 있습니다.")
    private String hl7EndpointUrl;

    @Size(max = 500, message = "주소는 500자까지 입력할 수 있습니다.")
    private String fhirEndpointUrl;

    private String apiKey;

    private String apiSecret;

    private String integrationConfig;
}