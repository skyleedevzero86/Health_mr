package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.ai.AiDataGrade;
import com.sleekydz86.core.ai.AiRequest;
import com.sleekydz86.core.ai.AiSource;
import com.sleekydz86.core.ai.AiSyntheticCatalog;
import com.sleekydz86.core.ai.AiTask;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

public final class AiPayloads {

    private AiPayloads() {
    }

    public static AiRequest healthProbe() {
        return AiRequest.of(AiTask.HEALTH_PROBE, AiSource.SYNTHETIC_HEALTH_PROBE, AiDataGrade.G0_SYNTHETIC,
                Map.of("probe", "ping"));
    }

    public static AiRequest syntheticEval(String caseId) {
        String text = AiSyntheticCatalog.text(caseId)
                .orElseThrow(() -> new IllegalArgumentException("등록되지 않은 합성 사례입니다"));
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("caseId", caseId);
        fields.put("text", text);
        return AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL, AiDataGrade.G0_SYNTHETIC, fields);
    }

    public static AiRequest opsMetrics(LocalDate date, long calls, long failures, long blocked, long p95Millis,
            BigDecimal costWon) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("date", date.toString());
        fields.put("calls", Long.toString(calls));
        fields.put("failures", Long.toString(failures));
        fields.put("blocked", Long.toString(blocked));
        fields.put("p95Millis", Long.toString(p95Millis));
        fields.put("costWon", costWon.setScale(4, RoundingMode.HALF_UP).toPlainString());
        return AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS, AiDataGrade.G1_OPERATIONAL, fields);
    }
}
