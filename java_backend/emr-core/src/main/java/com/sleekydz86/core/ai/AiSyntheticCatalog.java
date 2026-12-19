package com.sleekydz86.core.ai;

import java.util.Map;
import java.util.Optional;

public final class AiSyntheticCatalog {

    private static final Map<String, String> CASES = Map.of(
            "case-01", "가상환자 김가명 혈압 측정 기록 요약 시험 문장",
            "case-02", "가상 외래 예약 안내 문장을 짧게 바꾸는 시험",
            "case-03", "가상 약 복용 안내 문장의 맞춤법을 확인하는 시험");

    private AiSyntheticCatalog() {
    }

    public static Optional<String> text(String caseId) {
        return Optional.ofNullable(CASES.get(caseId));
    }
}
