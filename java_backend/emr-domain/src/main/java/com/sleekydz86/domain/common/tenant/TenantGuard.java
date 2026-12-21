package com.sleekydz86.domain.common.tenant;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.entity.BaseEntity;

public final class TenantGuard {

    private TenantGuard() {
    }

    public static <T extends BaseEntity> T requireOwned(T entity, String notFoundMessage) {
        String institution = TenantContext.requireTenantId();
        if (entity == null || entity.getInttCd() == null || !institution.equals(entity.getInttCd())) {
            throw new NotFoundException(notFoundMessage);
        }
        return entity;
    }
}
