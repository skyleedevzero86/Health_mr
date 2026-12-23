package com.sleekydz86.emrclinical.checkin.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "CheckInReassignGrant")
@Table(name = "check_in_reassign_grant",
        uniqueConstraints = @UniqueConstraint(name = "uk_check_in_reassign_grant_active",
                columnNames = {"intt_cd", "user_id", "active_marker"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CheckInReassignGrantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "grant_id")
    private Long grantId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "active_marker")
    private Integer activeMarker;

    @Column(name = "granted_by", nullable = false)
    private Long grantedBy;

    @Column(name = "reason", nullable = false, length = 200)
    private String reason;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;

    @Column(name = "revoked_by")
    private Long revokedBy;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Builder
    private CheckInReassignGrantEntity(String inttCd, Long userId, Integer activeMarker, Long grantedBy,
                                       String reason, LocalDateTime grantedAt) {
        this.inttCd = inttCd;
        this.userId = userId;
        this.activeMarker = activeMarker;
        this.grantedBy = grantedBy;
        this.reason = reason;
        this.grantedAt = grantedAt;
    }
}
