package com.sleekydz86.emrclinical.prescription.service;

import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PrescriptionSafetyService {

    private final DrugInfoService drugInfoService;

    @Value("${drug-info.api.validation.enabled:true}")
    private boolean drugValidationEnabled;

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
}
