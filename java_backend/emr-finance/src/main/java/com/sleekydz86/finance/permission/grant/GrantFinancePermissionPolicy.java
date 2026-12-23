package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class GrantFinancePermissionPolicy implements FinancePermissionPolicy {

    private final FinancePermissionService permissionService;

    @Override
    public boolean canWaiveFee(Long userId) {
        return allows(userId, FinancePermission.FEE_WAIVE);
    }

    @Override
    public boolean canRefundFee(Long userId) {
        return allows(userId, FinancePermission.FEE_REFUND);
    }

    @Override
    public boolean canGrantExceptionPass(Long userId) {
        return allows(userId, FinancePermission.PARKING_EXCEPTION_GRANT);
    }

    @Override
    public boolean canManagePolicy(Long userId) {
        return allows(userId, FinancePermission.POLICY_MANAGE);
    }

    @Override
    public boolean canCancelFee(Long userId) {
        return allows(userId, FinancePermission.FEE_CANCEL);
    }

    @Override
    public boolean canViewVehicleNumber(Long userId) {
        return allows(userId, FinancePermission.VEHICLE_NUMBER_VIEW);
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
