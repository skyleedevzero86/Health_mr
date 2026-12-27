package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.common.exception.custom.ValidationException;

import java.util.Arrays;

public enum StatisticsUnit {
    DAILY("일별", "시  간", "metric_hour"),
    PERIOD("기간별", "일  자", "dateDiff('day', toDate(:startDate), metric_date)"),
    MONTHLY("월별", "일  자", "dateDiff('day', toDate(:startDate), metric_date)"),
    YEARLY("월별", "월", "toMonth(metric_date)");

    private final String label;
    private final String heading;
    private final String bucket;

    StatisticsUnit(String label, String heading, String bucket) {
        this.label = label;
        this.heading = heading;
        this.bucket = bucket;
    }

    public static StatisticsUnit of(String value) {
        return Arrays.stream(values())
                .filter(unit -> unit.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new ValidationException("기간 단위는 DAILY, PERIOD, MONTHLY, YEARLY 가운데 하나로 골라 주세요."));
    }

    public String label() {
        return label;
    }

    public String heading() {
        return heading;
    }

    public String bucket() {
        return bucket;
    }
}
