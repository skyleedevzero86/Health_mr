package com.sleekydz86.emrclinical.prescription.api;

import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionApiResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionSearchRequest;
import com.sleekydz86.emrclinical.prescription.api.exception.AdministrativeActionApiException;
import com.sleekydz86.emrclinical.prescription.api.exception.DrugApiUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdministrativeActionApiClientImpl implements AdministrativeActionApiClient {

    private final WebClient administrativeActionWebClient;
    private final PublicDrugApi publicApi = new PublicDrugApi("행정처분 정보 서비스");

    @Value("${drug-administrative-action.api.service-key}")
    private String serviceKey;

    @Value("${drug-administrative-action.api.retry.max-attempts:3}")
    private int maxRetryAttempts;

    @Value("${drug-administrative-action.api.retry.delay:1000}")
    private long retryDelay;

    @Override
    public Mono<AdministrativeActionApiResponse> searchAdministrativeActions(
            AdministrativeActionSearchRequest request) {
        try {
            Map<String, Object> conditions = new LinkedHashMap<>();
            conditions.put("type", request.getType() != null ? request.getType() : "json");
            conditions.put("order", request.getOrder() != null ? request.getOrder() : "Y");
            conditions.put("entp_name", request.getEntpName());
            conditions.put("item_name", request.getItemName());
            conditions.put("item_seq", request.getItemSeq());
            conditions.put("pageNo", request.getPageNo());
            conditions.put("numOfRows", request.getNumOfRows());

            Mono<AdministrativeActionApiResponse> answer = administrativeActionWebClient.get()
                    .uri(builder -> PublicDrugApi.address(builder, "/getMdcinExaathrList04", serviceKey, conditions))
                    .retrieve()
                    .bodyToMono(AdministrativeActionApiResponse.class);
            return publicApi.call(answer, maxRetryAttempts, retryDelay);
        } catch (RuntimeException e) {
            log.error("행정처분 정보 서비스 요청을 만들지 못했습니다. 까닭={}", e.getClass().getSimpleName());
            return Mono.error(new DrugApiUnavailableException());
        }
    }

    @Override
    public Mono<AdministrativeActionApiResponse> getActionsByItemSeq(String itemSeq) {
        if (itemSeq == null || itemSeq.isBlank()) {
            return Mono.error(new AdministrativeActionApiException("품목기준코드는 필수입니다."));
        }

        AdministrativeActionSearchRequest request = AdministrativeActionSearchRequest.builder()
                .itemSeq(itemSeq)
                .order("Y")
                .pageNo(1)
                .numOfRows(10)
                .type("json")
                .build();

        return searchAdministrativeActions(request);
    }

    @Override
    public Mono<AdministrativeActionApiResponse> getActionsByItemName(String itemName) {
        if (itemName == null || itemName.isBlank()) {
            return Mono.error(new AdministrativeActionApiException("제품명은 필수입니다."));
        }

        AdministrativeActionSearchRequest request = AdministrativeActionSearchRequest.builder()
                .itemName(itemName)
                .order("Y")
                .pageNo(1)
                .numOfRows(10)
                .type("json")
                .build();

        return searchAdministrativeActions(request);
    }

    @Override
    public Mono<AdministrativeActionApiResponse> getActionsByEntpName(String entpName) {
        if (entpName == null || entpName.isBlank()) {
            return Mono.error(new AdministrativeActionApiException("업체명은 필수입니다."));
        }

        AdministrativeActionSearchRequest request = AdministrativeActionSearchRequest.builder()
                .entpName(entpName)
                .order("Y")
                .pageNo(1)
                .numOfRows(10)
                .type("json")
                .build();

        return searchAdministrativeActions(request);
    }
}
