package com.sleekydz86.core.security.jwt;

import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
import java.time.Instant;
import java.util.Collection;

public interface TokenRevocationStore {

    record Status(boolean accountActive, boolean sessionRevoked, Instant userRevokedAt) {

        boolean revokes(LoginSession session) {
            return !accountActive || sessionRevoked || (userRevokedAt != null && !session.startedAt().isAfter(userRevokedAt));
        }
    }

    Status find(Long userId, String sessionId);

    void revokeSession(Long userId, String sessionId);

    void revokeUsers(Collection<Long> userIds, Instant revokedAt);
}
