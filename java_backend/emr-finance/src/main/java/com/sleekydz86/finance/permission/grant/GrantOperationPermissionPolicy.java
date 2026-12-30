package com.sleekydz86.finance.permission.grant;

import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class GrantOperationPermissionPolicy implements OperationPermissionPolicy {

    private final FinancePermissionService permissionService;
    private final FinancePermissionGrantRepository grantRepository;

    @Override
    public boolean isAllowed(Long userId, OperationPermission permission) {
        return permissionService.isAllowed(userId, FinancePermission.valueOf(permission.name()));
    }

    @Override
    public void require(Long userId, OperationPermission permission) {
        permissionService.require(userId, FinancePermission.valueOf(permission.name()));
    }

    @Override
    public boolean managesPeople(Long userId) {
        return permissionService.managesPeople(userId);
    }

    @Override
    public List<Long> holders(String institution, OperationPermission permission) {
        return grantRepository.findActiveHolders(institution, FinancePermission.valueOf(permission.name()));
    }

    @Override
    public void revokeAll(Long actorId, Long userId, String reason) {
        permissionService.revokeAll(actorId, userId, reason);
    }

    @Override
    public void revokeIn(Long actorId, Long userId, String institution, String reason) {
        permissionService.revokeIn(actorId, userId, institution, reason);
    }
}
