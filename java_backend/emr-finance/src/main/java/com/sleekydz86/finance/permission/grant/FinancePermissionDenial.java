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

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "finance_permission_denial", uniqueConstraints = @UniqueConstraint(
        name = "uk_finance_permission_denial_day",
        columnNames = {"intt_cd", "user_id", "permission", "denied_on"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FinancePermissionDenial {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "denial_id")
    private Long denialId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String institutionCode;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 40)
    private FinancePermission permission;

    @Column(name = "denied_on", nullable = false)
    private LocalDate deniedOn;

    @Column(name = "attempt_count", nullable = false)
    private long attemptCount;

    @Column(name = "first_denied_at", nullable = false)
    private LocalDateTime firstDeniedAt;

    @Column(name = "last_denied_at", nullable = false)
    private LocalDateTime lastDeniedAt;
}
