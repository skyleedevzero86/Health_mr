package com.sleekydz86.finance.permission.grant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "finance_permission_grant", uniqueConstraints = @UniqueConstraint(
        name = "uk_finance_permission_grant_active",
        columnNames = {"intt_cd", "user_id", "permission", "active_marker"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FinancePermissionGrant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "grant_id")
    private Long grantId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String institutionCode;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 40)
    private FinancePermission permission;

    @Column(name = "active_marker")
    private Integer activeMarker;

    @Column(name = "granted_by", nullable = false)
    private Long grantedBy;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;

    @Column(name = "grant_reason", nullable = false, length = 200)
    private String grantReason;

    @Column(name = "revoked_by")
    private Long revokedBy;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    public static FinancePermissionGrant grant(String institutionCode, Long userId, FinancePermission permission,
                                               Long grantedBy, String reason, LocalDateTime at) {
        FinancePermissionGrant grant = new FinancePermissionGrant();
        grant.institutionCode = institutionCode;
        grant.userId = userId;
        grant.permission = permission;
        grant.activeMarker = 1;
        grant.grantedBy = grantedBy;
        grant.grantReason = reason;
        grant.grantedAt = at;
        return grant;
    }

    public boolean isActive() {
        return activeMarker != null;
    }
}
