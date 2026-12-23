package com.sleekydz86.emrclinical.checkin.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "CheckInAssignmentHistory")
@Table(name = "check_in_assignment_history",
        indexes = @Index(name = "idx_assignment_history_check_in", columnList = "check_in_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CheckInAssignmentHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "check_in_id", nullable = false)
    private Long checkInId;

    @Column(name = "doctor_id")
    private Long doctorId;

    @Column(name = "actor_id")
    private Long actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20)
    private AssignmentAction action;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    public CheckInAssignmentHistoryEntity(String inttCd, Long checkInId, Long doctorId, Long actorId,
                                          AssignmentAction action) {
        this(inttCd, checkInId, doctorId, actorId, action, null);
    }

    public CheckInAssignmentHistoryEntity(String inttCd, Long checkInId, Long doctorId, Long actorId,
                                          AssignmentAction action, String reason) {
        this.inttCd = inttCd;
        this.checkInId = checkInId;
        this.doctorId = doctorId;
        this.actorId = actorId;
        this.action = action;
        this.reason = reason;
        this.occurredAt = LocalDateTime.now();
    }
}
