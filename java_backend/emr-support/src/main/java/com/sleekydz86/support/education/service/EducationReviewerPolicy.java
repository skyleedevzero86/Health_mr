package com.sleekydz86.support.education.service;

import com.sleekydz86.core.tenant.TenantContext;

final class EducationReviewerPolicy {

    private EducationReviewerPolicy() {
    }

    static boolean canReview() {
        return TenantContext.getTenantId() != null;
    }
}
