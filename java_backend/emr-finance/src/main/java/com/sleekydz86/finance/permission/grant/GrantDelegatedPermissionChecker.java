package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.core.common.interceptor.DelegatedPermissionChecker;
import com.sleekydz86.core.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
@RequiredArgsConstructor
public class GrantDelegatedPermissionChecker implements DelegatedPermissionChecker {

    private final FinancePermissionService permissionService;

    @Override
    public boolean holdsAll(Long userId, String... permissions) {
        return TenantContext.getTenantId() != null && permissions.length > 0
                && Arrays.stream(permissions)
                .map(FinancePermission::valueOf)
                .allMatch(permission -> permissionService.isAllowed(userId, permission));
    }
}
