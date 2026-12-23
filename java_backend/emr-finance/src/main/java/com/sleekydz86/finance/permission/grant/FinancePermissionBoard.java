package com.sleekydz86.finance.permission.grant;

import java.time.LocalDateTime;
import java.util.List;

public record FinancePermissionBoard(List<Member> members, List<Grant> grants) {

    public record Member(Long userId, String name, String role, boolean self) {
    }

    public record Grant(Long grantId, Long userId, String userName, String permission, boolean active,
                        String grantedByName, LocalDateTime grantedAt, String grantReason,
                        String revokedByName, LocalDateTime revokedAt) {
    }
}
