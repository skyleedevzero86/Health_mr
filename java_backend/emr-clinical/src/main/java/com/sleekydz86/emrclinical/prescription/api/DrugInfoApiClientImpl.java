package com.sleekydz86.emrclinical.prescription.api;

import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoApiResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoSearchRequest;
import com.sleekydz86.emrclinical.prescription.api.exception.DrugApiUnavailableException;
import com.sleekydz86.emrclinical.prescription.api.exception.DrugInfoApiException;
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
public class DrugInfoApiClientImpl implements DrugInfoApiClient {
    
    private final WebClient drugInfoWebClient;
    private final PublicDrugApi publicApi = new PublicDrugApi("의약품 정보 서비스");
    
    @Value("${drug-info.api.service-key}")
    private String serviceKey;
    
    @Value("${drug-info.api.retry.max-attempts:3}")
    private int maxRetryAttempts;
    
    @Value("${drug-info.api.retry.delay:1000}")
    private long retryDelay;
    
    @Override
    public Mono<DrugInfoApiResponse> searchDrugInfo(DrugInfoSearchRequest request) {
        try {
            Map<String, Object> conditions = new LinkedHashMap<>();
            conditions.put("type", "json");
            conditions.put("itemName", request.getItemName());
            conditions.put("itemSeq", request.getItemSeq());
            conditions.put("entpName", request.getEntpName());
            conditions.put("pageNo", request.getPageNo());
            conditions.put("numOfRows", request.getNumOfRows());

            Mono<DrugInfoApiResponse> answer = drugInfoWebClient.get()
                    .uri(builder -> PublicDrugApi.address(builder, "/getDrbEasyDrugList", serviceKey, conditions))
                    .retrieve()
                    .bodyToMono(DrugInfoApiResponse.class);
            return publicApi.call(answer, maxRetryAttempts, retryDelay);
        } catch (RuntimeException e) {
            log.error("의약품 정보 서비스 요청을 만들지 못했습니다. 까닭={}", e.getClass().getSimpleName());
            return Mono.error(new DrugApiUnavailableException());
        }
    }
    
    @Override
    public Mono<DrugInfoApiResponse> getDrugInfoByItemSeq(String itemSeq) {
        if (itemSeq == null || itemSeq.isBlank()) {
            return Mono.error(new DrugInfoApiException("품목기준코드는 필수입니다."));
        }
        
        DrugInfoSearchRequest request = DrugInfoSearchRequest.builder()
                .itemSeq(itemSeq)
                .pageNo(1)
                .numOfRows(1)
                .build();
        
        return searchDrugInfo(request);
    }
    
    @Override
    public Mono<DrugInfoApiResponse> getDrugInfoByItemName(String itemName) {
        if (itemName == null || itemName.isBlank()) {
            return Mono.error(new DrugInfoApiException("제품명은 필수입니다."));
        }
        
        DrugInfoSearchRequest request = DrugInfoSearchRequest.builder()
                .itemName(itemName)
                .pageNo(1)
                .numOfRows(10)
                .build();
        
        return searchDrugInfo(request);
    }
}

