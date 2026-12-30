package com.sleekydz86.domain.user.entity;

import com.sleekydz86.domain.user.type.SuspensionEnd;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.type.SuspensionScope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "AccountSuspension")
@Table(name = "account_suspension",
        uniqueConstraints = @UniqueConstraint(name = "uk_account_suspension_active", columnNames = "active_owner"),
        indexes = {
                @Index(name = "idx_account_suspension_list", columnList = "intt_cd, suspended_at"),
                @Index(name = "idx_account_suspension_user", columnList = "user_id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountSuspensionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "suspension_id")
    private Long suspensionId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, columnDefinition = "VARCHAR(20)")
    private SuspensionReason reason;

    @Column(name = "note", length = 200)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, columnDefinition = "VARCHAR(20)")
    private SuspensionScope scope;

    @Column(name = "was_primary", nullable = false)
    private boolean wasPrimary;

    @Column(name = "employee_no", length = 30, updatable = false)
    private String employeeNo;

    @Column(name = "active_owner", length = 40)
    private String activeOwner;

    @Column(name = "suspended_at", nullable = false, updatable = false)
    private LocalDateTime suspendedAt;

    @Column(name = "suspended_by", nullable = false, updatable = false)
    private Long suspendedBy;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "ended_by")
    private Long endedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_kind", columnDefinition = "VARCHAR(20)")
    private SuspensionEnd endKind;

    @Column(name = "new_employee_no", length = 30)
    private String newEmployeeNo;

    public static AccountSuspensionEntity start(String inttCd, UserEntity user, SuspensionReason reason, String note,
                                                SuspensionScope scope, boolean wasPrimary, Long actorId) {
        AccountSuspensionEntity suspension = new AccountSuspensionEntity();
        suspension.inttCd = inttCd;
        suspension.userId = user.getId();
        suspension.employeeNo = user.getEmployeeNo();
        suspension.scope = scope;
        suspension.wasPrimary = wasPrimary;
        suspension.activeOwner = ownerKey(inttCd, user.getId());
        suspension.suspendedAt = LocalDateTime.now();
        suspension.suspendedBy = actorId;
        suspension.explain(reason, note);
        return suspension;
    }

    public static String ownerKey(String inttCd, Long userId) {
        return inttCd + ":" + userId;
    }

    public void explain(SuspensionReason reason, String note) {
        this.reason = reason;
        this.note = note == null || note.isBlank() ? null : note.trim();
    }

    public void limitToInstitution(boolean wasPrimary) {
        this.scope = SuspensionScope.INSTITUTION;
        this.wasPrimary = wasPrimary;
    }

    public void end(SuspensionEnd kind, Long actorId, String newEmployeeNo) {
        if (activeOwner == null) {
            throw new IllegalStateException("이미 끝난 정지 기록입니다.");
        }
        this.activeOwner = null;
        this.endedAt = LocalDateTime.now();
        this.endedBy = actorId;
        this.endKind = kind;
        this.newEmployeeNo = newEmployeeNo;
    }

    public boolean isActive() {
        return activeOwner != null;
    }
}
