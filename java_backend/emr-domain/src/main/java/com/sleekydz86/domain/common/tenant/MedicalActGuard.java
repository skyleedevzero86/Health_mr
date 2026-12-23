package com.sleekydz86.domain.common.tenant;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;

public final class MedicalActGuard {

    private static final String DENIED_MESSAGE = "의료행위는 의료진만 할 수 있습니다. 시스템 관리자는 조회와 관리 업무만 할 수 있습니다.";

    private MedicalActGuard() {
    }

    public static void requireClinician() {
        if (TenantContext.isAdmin()) {
            throw new ForbiddenException(DENIED_MESSAGE);
        }
    }
}
