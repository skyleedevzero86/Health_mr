package com.sleekydz86.emrclinical.prescription.dur.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.prescription.dto.ContraindicationCheckResult;
import com.sleekydz86.emrclinical.prescription.dur.dto.ContraindicationPage;
import com.sleekydz86.emrclinical.prescription.dur.dto.ContraindicationRow;
import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ContraindicationQueryService {

    private static final int MIN_WORD = 2;
    private static final int MAX_WORD = 100;
    private static final int MAX_SIZE = 100;
    private static final int MAX_CODES = 20;

    private final DurContraindicationRepository contraindications;
    private final PrescriptionSafetyService safetyService;

    @Transactional(readOnly = true)
    public ContraindicationPage search(String keyword, int page, int size) {
        String word = keyword == null ? "" : keyword.strip();
        if (word.length() < MIN_WORD || word.length() > MAX_WORD) {
            throw new ValidationException("약 이름이나 제품 코드는 2자에서 100자까지 적어 주세요.");
        }
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new ValidationException("쪽 번호는 0부터이고 한 쪽은 1건에서 100건까지입니다.");
        }
        String pattern = word.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        String code = word.matches("\\d{8}") ? "0" + word : word;
        Slice<DurContraindicationEntity> found = contraindications.search(code, pattern, PageRequest.of(page, size));
        boolean loaded = found.hasContent() || loaded();
        return new ContraindicationPage(loaded, found.map(ContraindicationRow::of).getContent(), page, size, found.hasNext());
    }

    @Transactional(readOnly = true)
    public ContraindicationCheckResult check(List<String> itemSeqs) {
        List<String> codes = itemSeqs == null ? List.of() : itemSeqs.stream().filter(Objects::nonNull).map(String::strip)
                .filter(code -> !code.isEmpty()).distinct().toList();
        if (codes.size() < 2 || codes.size() > MAX_CODES) {
            throw new ValidationException("서로 다른 품목기준코드를 2개에서 20개까지 골라 주세요.");
        }
        return loaded() ? safetyService.checkContraindications(codes) : ContraindicationCheckResult.unavailable(codes);
    }

    private boolean loaded() {
        return contraindications.existsByIdGreaterThan(0L);
    }
}
