package com.sleekydz86.emrclinical.prescription.service;

import com.sleekydz86.emrclinical.prescription.api.DrugInfoApiClient;
import com.sleekydz86.emrclinical.prescription.api.PublicDrugApi;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoApiResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoItemResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoSearchRequest;
import com.sleekydz86.emrclinical.prescription.api.exception.DrugInfoApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class DrugInfoService {

    private static final String SOURCE = "의약품 정보 서비스";

    private final DrugInfoApiClient apiClient;
    private final RedisTemplate<String, Object> redisTemplate;

    @Value("${drug-info.api.cache.enabled:true}")
    private boolean cacheEnabled;

    @Value("${drug-info.api.cache.ttl:86400}")
    private long cacheTtl;

    @Value("${drug-info.api.cache.prefix:drug:info:}")
    private String cachePrefix;

    public List<DrugInfoItemResponse> searchDrugInfo(DrugInfoSearchRequest request) {
        String cacheKey = buildCacheKey(request);
        if (cached(cacheKey) instanceof List<?> kept) {
            return kept.stream().map(DrugInfoItemResponse.class::cast).toList();
        }
        List<DrugInfoItemResponse> items = answered(apiClient.searchDrugInfo(request).block());
        if (!items.isEmpty()) {
            keep(cacheKey, new ArrayList<>(items));
        }
        return items;
    }

    public DrugInfoItemResponse getDrugInfoByItemSeq(String itemSeq) {
        if (itemSeq == null || itemSeq.isBlank()) {
            throw new DrugInfoApiException("품목기준코드는 필수입니다.");
        }
        String cacheKey = cachePrefix + "itemSeq:" + itemSeq;
        if (cached(cacheKey) instanceof DrugInfoItemResponse kept) {
            return kept;
        }
        List<DrugInfoItemResponse> items = answered(apiClient.getDrugInfoByItemSeq(itemSeq).block());
        if (items.isEmpty()) {
            return null;
        }
        keep(cacheKey, items.get(0));
        return items.get(0);
    }

    private static List<DrugInfoItemResponse> answered(DrugInfoApiResponse answer) {
        DrugInfoResponse response = answer == null ? null : answer.getResponse();
        String code = response == null || response.getHeader() == null ? null : response.getHeader().getResultCode();
        return PublicDrugApi.found(SOURCE, code) ? response.getItems() : List.of();
    }

    private Object cached(String cacheKey) {
        if (!cacheEnabled) {
            return null;
        }
        try {
            return redisTemplate.opsForValue().get(cacheKey);
        } catch (RuntimeException e) {
            log.warn("의약품 정보 캐시를 읽지 못해 원래 서비스에 물어봅니다. 까닭={}", e.getClass().getSimpleName());
            return null;
        }
    }

    private void keep(String cacheKey, Object value) {
        if (!cacheEnabled) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(cacheKey, value, Duration.ofSeconds(cacheTtl));
        } catch (RuntimeException e) {
            log.warn("의약품 정보를 캐시에 남기지 못했습니다. 까닭={}", e.getClass().getSimpleName());
        }
    }

    public List<DrugInfoItemResponse> searchDrugInfoByItemName(String itemName) {
        if (itemName == null || itemName.isBlank()) {
            throw new DrugInfoApiException("제품명은 필수입니다.");
        }

        DrugInfoSearchRequest request = DrugInfoSearchRequest.builder()
                .itemName(itemName)
                .pageNo(1)
                .numOfRows(10)
                .build();

        return searchDrugInfo(request);
    }

    public boolean validateDrugCode(String drugCode) {
        if (drugCode == null || drugCode.isBlank()) {
            return false;
        }

        DrugInfoItemResponse drugInfo = getDrugInfoByItemSeq(drugCode);
        return drugInfo != null;
    }

    public List<String> checkDrugInteractions(List<String> drugCodes) {
        if (drugCodes == null || drugCodes.size() < 2) {
            return Collections.emptyList();
        }

        return drugCodes.stream()
                .map(this::getDrugInfoByItemSeq)
                .filter(item -> item != null && item.getIntrcQesitm() != null && !item.getIntrcQesitm().isBlank())
                .map(DrugInfoItemResponse::getIntrcQesitm)
                .collect(Collectors.toList());
    }

    public String buildSpecialNote(DrugInfoItemResponse drugInfo) {
        if (drugInfo == null) {
            return null;
        }

        StringBuilder note = new StringBuilder();

        if (drugInfo.getAtpnWarnQesitm() != null && !drugInfo.getAtpnWarnQesitm().isBlank()) {
            note.append("[주의사항 경고]\n").append(drugInfo.getAtpnWarnQesitm()).append("\n\n");
        }

        if (drugInfo.getAtpnQesitm() != null && !drugInfo.getAtpnQesitm().isBlank()) {
            note.append("[주의사항]\n").append(drugInfo.getAtpnQesitm()).append("\n\n");
        }

        if (drugInfo.getSeQesitm() != null && !drugInfo.getSeQesitm().isBlank()) {
            note.append("[부작용]\n").append(drugInfo.getSeQesitm());
        }

        return note.length() > 0 ? note.toString() : null;
    }

    private String buildCacheKey(DrugInfoSearchRequest request) {
        return cachePrefix + "search:" + Stream.of(request.getItemSeq(), request.getItemName(), request.getEntpName(),
                        request.getPageNo(), request.getNumOfRows())
                .map(value -> value == null ? "" : URLEncoder.encode(value.toString().strip(), StandardCharsets.UTF_8))
                .collect(Collectors.joining(":"));
    }
}
