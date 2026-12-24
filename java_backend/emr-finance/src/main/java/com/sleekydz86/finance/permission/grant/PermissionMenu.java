package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.user.type.RoleType;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public enum PermissionMenu {
    PAYMENT(FinancePermission.PAYMENT_VIEW, FinancePermission.PAYMENT_REGISTER, FinancePermission.CASH_COLLECT,
            FinancePermission.PAYMENT_COMPLETE, FinancePermission.PAYMENT_CANCEL, FinancePermission.PAYMENT_REFUND),
    PAYMENT_RECOVERY(FinancePermission.PAYMENT_RECOVERY_VIEW, FinancePermission.PAYMENT_RECOVERY_RETRY),
    CERTIFICATE_FEE(FinancePermission.FEE_VIEW, FinancePermission.FEE_BILL, FinancePermission.CASH_COLLECT,
            FinancePermission.FEE_CANCEL, FinancePermission.FEE_WAIVE, FinancePermission.FEE_REFUND),
    PARKING_PASS(FinancePermission.PARKING_VIEW, FinancePermission.PARKING_ISSUE, FinancePermission.PARKING_USE,
            FinancePermission.PARKING_CANCEL, FinancePermission.PARKING_CORRECT,
            FinancePermission.VEHICLE_NUMBER_VIEW),
    SURVEY(FinancePermission.SURVEY_VIEW, FinancePermission.SURVEY_MANAGE);

    private final FinancePermission view;
    private final List<FinancePermission> permissions;

    PermissionMenu(FinancePermission view, FinancePermission... actions) {
        this.view = view;
        EnumSet<FinancePermission> all = EnumSet.of(view, actions);
        this.permissions = Arrays.stream(FinancePermission.values()).filter(all::contains).toList();
    }

    public static PermissionMenu of(String name) {
        return Arrays.stream(values())
                .filter(menu -> menu.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("추가할 수 있는 메뉴가 아닙니다."));
    }

    public FinancePermission view() {
        return view;
    }

    public boolean requiresView() {
        return this != SURVEY;
    }

    public List<FinancePermission> permissions() {
        return permissions;
    }

    static boolean contains(FinancePermission permission) {
        return Arrays.stream(values()).anyMatch(menu -> menu.permissions.contains(permission));
    }

    static boolean isShared(FinancePermission permission) {
        return Arrays.stream(values()).filter(menu -> menu.permissions.contains(permission)).count() > 1;
    }

    static Set<PermissionMenu> affectedBy(Set<FinancePermission> removed, Set<FinancePermission> held, RoleType role) {
        return Arrays.stream(values())
                .filter(menu -> menu.permissions.stream().anyMatch(removed::contains))
                .filter(menu -> menu.isOpenTo(role, held))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(PermissionMenu.class)));
    }

    private boolean isOpenTo(RoleType role, Set<FinancePermission> held) {
        if (role == RoleType.STAFF) {
            return requiresView() || held.contains(FinancePermission.SURVEY_MANAGE);
        }
        return requiresView() ? held.contains(view) : permissions.stream().anyMatch(held::contains);
    }

    boolean isSharedWithOpenMenu(FinancePermission permission, Set<FinancePermission> held) {
        return Arrays.stream(values())
                .filter(menu -> menu != this)
                .anyMatch(menu -> menu.permissions.contains(permission) && held.contains(menu.view));
    }
}
