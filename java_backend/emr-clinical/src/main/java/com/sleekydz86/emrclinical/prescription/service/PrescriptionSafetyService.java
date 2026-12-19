package com.sleekydz86.emrclinical.prescription.service;

import com.sleekydz86.emrclinical.prescription.dto.ContraindicationCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.ContraindicationNotice;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import com.sleekydz86.emrclinical.prescription.dur.entity.DrugCodeMappingEntity;
import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import com.sleekydz86.emrclinical.prescription.dur.repository.DrugCodeMappingRepository;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PrescriptionSafetyService {

    private final DrugInfoService drugInfoService;
    private final DrugCodeMappingRepository drugCodeMappingRepository;
    private final DurContraindicationRepository durContraindicationRepository;

    @Value("${drug-info.api.validation.enabled:true}")
    private boolean drugValidationEnabled;

    @Value("${dur.check.enabled:true}")
    private boolean durCheckEnabled;

    public SafetyCheckResult checkItems(List<PrescriptionItemCreateRequest> items) {
        if (items == null) {
            return SafetyCheckResult.skipped();
        }
        List<String> drugCodes = items.stream()
                .filter(Objects::nonNull)
                .map(PrescriptionItemCreateRequest::getDrugCode)
                .filter(code -> code != null && !code.isBlank())
                .collect(Collectors.toList());
        return check(drugCodes);
    }

    public SafetyCheckResult check(List<String> drugCodes) {
        return checkNotices(drugCodes).withContraindication(checkContraindications(drugCodes));
    }

    private SafetyCheckResult checkNotices(List<String> drugCodes) {
        if (!drugValidationEnabled || drugCodes == null || drugCodes.size() < 2) {
            return SafetyCheckResult.skipped();
        }
        try {
            List<String> notices = drugInfoService.checkDrugInteractions(drugCodes);
            return SafetyCheckResult.checked(notices == null ? List.of() : notices);
        } catch (RuntimeException e) {
            log.warn("처방 안전 확인을 할 수 없어 확인 불가로 처리합니다. reason={}", e.getClass().getSimpleName());
            return SafetyCheckResult.unavailable();
        }
    }

    private ContraindicationCheckResult checkContraindications(List<String> drugCodes) {
        if (!durCheckEnabled || drugCodes == null) {
            return ContraindicationCheckResult.skipped();
        }
        List<String> distinctCodes = drugCodes.stream().distinct().collect(Collectors.toList());
        if (distinctCodes.size() < 2) {
            return ContraindicationCheckResult.skipped();
        }
        try {
            Map<String, Set<String>> productsByItem = new HashMap<>();
            Map<String, Set<String>> itemsByProduct = new HashMap<>();
            for (DrugCodeMappingEntity mapping : drugCodeMappingRepository.findByItemSeqs(distinctCodes)) {
                productsByItem.computeIfAbsent(mapping.getItemSeq(), key -> new LinkedHashSet<>())
                        .add(mapping.getProductCode());
                itemsByProduct.computeIfAbsent(mapping.getProductCode(), key -> new LinkedHashSet<>())
                        .add(mapping.getItemSeq());
            }
            List<String> unverified = distinctCodes.stream()
                    .filter(code -> !productsByItem.containsKey(code))
                    .collect(Collectors.toList());
            if (itemsByProduct.size() < 2) {
                return ContraindicationCheckResult.checked(List.of(), unverified);
            }
            return ContraindicationCheckResult.checked(
                    findNotices(itemsByProduct), unverified);
        } catch (RuntimeException e) {
            log.warn("병용금기 확인을 할 수 없어 확인 불가로 처리합니다. reason={}", e.getClass().getSimpleName());
            return ContraindicationCheckResult.unavailable(distinctCodes);
        }
    }

    private List<ContraindicationNotice> findNotices(Map<String, Set<String>> itemsByProduct) {
        Map<String, ContraindicationNotice> unique = new LinkedHashMap<>();
        for (DurContraindicationEntity pair : durContraindicationRepository.findPairsAmong(itemsByProduct.keySet())) {
            Set<String> itemsA = itemsByProduct.getOrDefault(pair.getProductCodeA(), Set.of());
            Set<String> itemsB = itemsByProduct.getOrDefault(pair.getProductCodeB(), Set.of());
            for (String itemA : itemsA) {
                for (String itemB : itemsB) {
                    if (itemA.equals(itemB)) {
                        continue;
                    }
                    String first = itemA.compareTo(itemB) <= 0 ? itemA : itemB;
                    String second = itemA.compareTo(itemB) <= 0 ? itemB : itemA;
                    String key = first + "|" + second + "|" + pair.getReason();
                    unique.putIfAbsent(key, new ContraindicationNotice(itemA, itemB, pair.getProductNameA(),
                            pair.getProductNameB(), pair.getNoticeNo(), pair.getReason()));
                }
            }
        }
        return new ArrayList<>(unique.values());
    }
}
