package com.sleekydz86.core.tenant;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;

import java.util.List;

public class TenantContext {

    private static final ThreadLocal<String> TENANT_ID = new ThreadLocal<>();
    private static final ThreadLocal<List<String>> TENANT_IDS = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IS_ADMIN = new ThreadLocal<>();
    public static final String MISSING_TENANT_MESSAGE = "현재 기관이 확인되지 않아 기관 자료에 접근할 수 없습니다.";

    public static void setTenantId(String tenantId) {
        TENANT_ID.set(tenantId);
    }

    public static String getTenantId() {
        return TENANT_ID.get();
    }

    public static String requireTenantId() {
        String tenantId = TENANT_ID.get();
        if (tenantId == null || tenantId.isBlank()) {
            throw new ForbiddenException(MISSING_TENANT_MESSAGE);
        }
        return tenantId;
    }

    public static boolean hasMembershipWithoutCurrentTenant() {
        String tenantId = TENANT_ID.get();
        List<String> tenantIds = TENANT_IDS.get();
        return !isAdmin() && (tenantId == null || tenantId.isBlank()) && tenantIds != null && !tenantIds.isEmpty();
    }

    public static void setTenantIds(List<String> tenantIds) {
        TENANT_IDS.set(tenantIds);
    }

    public static List<String> getTenantIds() {
        return TENANT_IDS.get();
    }

    public static void setAdmin(boolean isAdmin) {
        IS_ADMIN.set(isAdmin);
    }

    public static boolean isAdmin() {
        return Boolean.TRUE.equals(IS_ADMIN.get());
    }

    public static void clear() {
        TENANT_ID.remove();
        TENANT_IDS.remove();
        IS_ADMIN.remove();
    }

    public static boolean shouldFilterByTenant() {
        return !isAdmin() && (getTenantId() != null || (getTenantIds() != null && !getTenantIds().isEmpty()));
    }

    public static boolean belongsToTenant(String institutionCode) {
        if (isAdmin()) {
            return true;
        }

        List<String> tenantIds = getTenantIds();
        if (tenantIds != null && !tenantIds.isEmpty()) {
            return tenantIds.contains(institutionCode);
        }

        String tenantId = getTenantId();
        return tenantId != null && tenantId.equals(institutionCode);
    }
}

