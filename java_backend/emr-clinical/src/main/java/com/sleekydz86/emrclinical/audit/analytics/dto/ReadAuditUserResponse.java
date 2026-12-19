package com.sleekydz86.emrclinical.audit.analytics.dto;

public record ReadAuditUserResponse(long userId, long readCount, long uniqueTargetCount) {
}
