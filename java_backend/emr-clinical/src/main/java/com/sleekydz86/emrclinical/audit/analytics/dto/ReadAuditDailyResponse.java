package com.sleekydz86.emrclinical.audit.analytics.dto;

import java.time.LocalDate;

public record ReadAuditDailyResponse(LocalDate metricDate, long readCount, long userCount) {
}
