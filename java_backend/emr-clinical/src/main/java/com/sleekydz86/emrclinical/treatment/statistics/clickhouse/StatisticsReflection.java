package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Schema(description = "통계 자료를 언제까지 모았는지")
public record StatisticsReflection(
        @Schema(description = "이 시각까지 저장된 업무 자료가 통계에 들어 있다") LocalDateTime reflectedAt,
        @Schema(description = "이 시각 뒤로 5분 넘게 새 자료를 모으지 못했으면 true") boolean delayed) {

    public static final String RULE = "숫자는 모두 ClickHouse 에 모은 자료로 센다. reflection 은 언제까지 모은 자료인지 알린다. "
            + "읽지 못하면 다른 곳에서 대신 세지 않고 503 으로 답한다";

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public String text() {
        return MINUTE.format(reflectedAt) + "까지 반영";
    }
}
