package com.sleekydz86.domain.permission;

import java.util.List;

public interface OperationPermissionPolicy {

    boolean isAllowed(Long userId, OperationPermission permission);

    void require(Long userId, OperationPermission permission);

    boolean managesPeople(Long userId);

    List<Long> holders(String institution, OperationPermission permission);

    void revokeAll(Long actorId, Long userId, String reason);

    void revokeIn(Long actorId, Long userId, String institution, String reason);
}
