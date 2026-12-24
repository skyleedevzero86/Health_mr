package com.sleekydz86.support.attendance.entity;

import com.sleekydz86.support.attendance.type.LeaveAction;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "LeaveHistory")
@Table(name = "leave_history", indexes = @Index(name = "idx_leave_history_leave", columnList = "leave_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LeaveHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "leave_id", nullable = false)
    private Long leaveId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20)
    private LeaveAction action;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    public LeaveHistoryEntity(String inttCd, Long leaveId, LeaveAction action, Long actorId, String reason) {
        this.inttCd = inttCd;
        this.leaveId = leaveId;
        this.action = action;
        this.actorId = actorId;
        this.reason = reason;
        this.occurredAt = LocalDateTime.now();
    }
}
