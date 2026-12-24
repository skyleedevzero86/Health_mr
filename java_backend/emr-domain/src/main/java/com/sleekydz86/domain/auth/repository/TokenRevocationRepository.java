package com.sleekydz86.domain.auth.repository;

import com.sleekydz86.domain.auth.entity.TokenRevocationEntity;
import com.sleekydz86.domain.user.type.AccountStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TokenRevocationRepository extends JpaRepository<TokenRevocationEntity, String> {

    interface Row {
        String getRevocationKey();

        Long getRevokedAtMs();
    }

    @Query("SELECT r.revocationKey AS revocationKey, r.revokedAtMs AS revokedAtMs FROM TokenRevocationEntity r WHERE r.revocationKey IN :keys")
    List<Row> findRows(@Param("keys") Collection<String> keys);

    @Query("SELECT u.accountStatus FROM User u WHERE u.id = :userId")
    Optional<AccountStatus> findAccountStatus(@Param("userId") Long userId);

    @Modifying
    @Query(value = """
            INSERT INTO token_revocation (revocation_key, user_id, revoked_at_ms, expires_at_ms)
            VALUES (:key, :userId, :revokedAt, :expiresAt)
            ON DUPLICATE KEY UPDATE revoked_at_ms = GREATEST(revoked_at_ms, VALUES(revoked_at_ms)),
                                    expires_at_ms = GREATEST(expires_at_ms, VALUES(expires_at_ms))
            """, nativeQuery = true)
    void record(@Param("key") String key, @Param("userId") Long userId,
                @Param("revokedAt") long revokedAt, @Param("expiresAt") long expiresAt);

    @Modifying
    @Query("DELETE FROM TokenRevocationEntity r WHERE r.expiresAtMs < :now")
    int deleteExpired(@Param("now") long now);
}
