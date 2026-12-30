package com.sleekydz86.domain.permission;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class OperationPermissionGate {

    private static final String DENIED_MESSAGE = "이 작업을 할 권한이 없습니다.";

    private final ObjectProvider<OperationPermissionPolicy> policies;

    public boolean isAllowed(Long userId, OperationPermission permission) {
        TenantContext.requireTenantId();
        if (TenantContext.isAdmin()) {
            return userId != null;
        }
        OperationPermissionPolicy policy = policies.getIfAvailable();
        return policy != null && policy.isAllowed(userId, permission);
    }

    public void require(Long userId, OperationPermission permission) {
        TenantContext.requireTenantId();
        if (TenantContext.isAdmin() && userId != null) {
            return;
        }
        OperationPermissionPolicy policy = policies.getIfAvailable();
        if (policy == null) {
            throw new ForbiddenException(DENIED_MESSAGE);
        }
        policy.require(userId, permission);
    }

    public boolean managesPeople(Long userId) {
        OperationPermissionPolicy policy = policies.getIfAvailable();
        return policy != null && policy.managesPeople(userId);
    }

    public List<Long> holders(String institution, OperationPermission permission) {
        OperationPermissionPolicy policy = policies.getIfAvailable();
        return policy == null ? List.of() : policy.holders(institution, permission);
    }

    public void revokeAll(Long actorId, Long userId, String reason) {
        policies.ifAvailable(policy -> policy.revokeAll(actorId, userId, reason));
    }

    public void revokeIn(Long actorId, Long userId, String institution, String reason) {
        policies.ifAvailable(policy -> policy.revokeIn(actorId, userId, institution, reason));
    }
}
