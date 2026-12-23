package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.domain.permission.EducationPermissionPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class GrantEducationPermissionPolicy implements EducationPermissionPolicy {

    private final FinancePermissionService permissionService;

    @Override
    public boolean canReview(Long userId) {
        return permissionService.isAllowed(userId, FinancePermission.EDUCATION_CONFIRM)
                || permissionService.isAllowed(userId, FinancePermission.EDUCATION_REJECT)
                || allows(userId, FinancePermission.EDUCATION_CONFIRM);
    }

    @Override
    public boolean canCreateCourse(Long userId) {
        return allows(userId, FinancePermission.EDUCATION_COURSE_CREATE);
    }

    @Override
    public boolean canConfirm(Long userId) {
        return allows(userId, FinancePermission.EDUCATION_CONFIRM);
    }

    @Override
    public boolean canReject(Long userId) {
        return allows(userId, FinancePermission.EDUCATION_REJECT);
    }

    private boolean allows(Long userId, FinancePermission permission) {
        try {
            permissionService.require(userId, permission);
            return true;
        } catch (ForbiddenException denied) {
            return false;
        }
    }
}
