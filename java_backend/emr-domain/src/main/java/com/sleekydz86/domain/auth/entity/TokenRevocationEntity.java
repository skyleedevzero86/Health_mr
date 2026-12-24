package com.sleekydz86.domain.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "token_revocation", indexes = @Index(name = "idx_token_revocation_expires", columnList = "expires_at_ms"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TokenRevocationEntity {

    @Id
    @Column(name = "revocation_key", length = 40, nullable = false)
    private String revocationKey;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "revoked_at_ms", nullable = false)
    private Long revokedAtMs;

    @Column(name = "expires_at_ms", nullable = false)
    private Long expiresAtMs;
}
