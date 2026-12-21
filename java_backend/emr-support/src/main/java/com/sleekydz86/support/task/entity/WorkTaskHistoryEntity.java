package com.sleekydz86.support.task.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "WorkTaskHistory")
@Table(name = "work_task_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkTaskHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private Long taskId;

    @Column(name = "intt_cd", nullable = false, updatable = false, length = 10)
    private String inttCd;

    @Column(name = "action", nullable = false, updatable = false, length = 20)
    private String action;

    @Column(name = "from_status", updatable = false, length = 20)
    private String fromStatus;

    @Column(name = "to_status", nullable = false, updatable = false, length = 20)
    private String toStatus;

    @Column(name = "from_assignee", updatable = false)
    private Long fromAssignee;

    @Column(name = "to_assignee", updatable = false)
    private Long toAssignee;

    @Column(name = "reason", updatable = false, length = 200)
    private String reason;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private Long actorUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Builder
    private WorkTaskHistoryEntity(Long taskId, String inttCd, String action, String fromStatus, String toStatus,
                                  Long fromAssignee, Long toAssignee, String reason, Long actorUserId, LocalDateTime createdAt) {
        this.taskId = taskId;
        this.inttCd = inttCd;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.fromAssignee = fromAssignee;
        this.toAssignee = toAssignee;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.createdAt = createdAt;
    }
}
