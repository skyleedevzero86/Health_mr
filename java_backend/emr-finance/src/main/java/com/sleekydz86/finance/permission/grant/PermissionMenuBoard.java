package com.sleekydz86.finance.permission.grant;

import java.util.List;
import java.util.Set;

public record PermissionMenuBoard(List<Menu> menus, List<Member> members) {

    public record Menu(PermissionMenu menu, FinancePermission view, List<FinancePermission> permissions,
                       List<FinancePermission> grantable, boolean viewRequired) {
    }

    public record Member(Long userId, String name, String role, Set<FinancePermission> permissions) {
    }
}
