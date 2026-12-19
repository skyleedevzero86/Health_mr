package com.sleekydz86.core.ai;

import java.util.Map;

public final class ForeignOrigin {

    private ForeignOrigin() {
    }

    public static AiRequest build() {
        return AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS, AiDataGrade.G1_OPERATIONAL,
                Map.of("date", "2026-12-16", "calls", "1"));
    }
}
