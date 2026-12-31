package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

public record StatisticsLoadState(long lastSuccessAt, long failures) {
}
