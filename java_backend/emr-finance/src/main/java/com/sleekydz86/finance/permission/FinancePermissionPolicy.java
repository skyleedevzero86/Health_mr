package com.sleekydz86.finance.permission;

public interface FinancePermissionPolicy {

    boolean canWaiveFee(Long userId);

    boolean canRefundFee(Long userId);

    boolean canGrantExceptionPass(Long userId);

    boolean canManagePolicy(Long userId);

    boolean canCancelFee(Long userId);

    boolean canViewVehicleNumber(Long userId);
}
