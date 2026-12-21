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

@Entity(name = "WorkTask")
@Table(name = "work_task", uniqueConstraints = @jakarta.persistence.UniqueConstraint(
        name = "uk_work_task_open_ref", columnNames = {"intt_cd", "open_ref_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkTaskEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "task_id")
    private Long taskId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "task_type", nullable = false, length = 30)
    private String taskType;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "priority", nullable = false, length = 10)
    private String priority;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "assignee_user_id")
    private Long assigneeUserId;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "ref_type", length = 30)
    private String refType;

    @Column(name = "ref_id", length = 40)
    private String refId;

    @Column(name = "open_ref_key", length = 120)
    private String openRefKey;

    @Column(name = "due_at")
    private LocalDateTime dueAt;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "version", nullable = false)
    private Long version;

    @Builder
    private WorkTaskEntity(String inttCd, String taskType, String title, String description, String priority,
                           String status, Long assigneeUserId, Long departmentId, String refType, String refId,
                           String openRefKey, LocalDateTime dueAt, Long createdBy, LocalDateTime now) {
        this.inttCd = inttCd;
        this.taskType = taskType;
        this.title = title;
        this.description = description;
        this.priority = priority;
        this.status = status;
        this.assigneeUserId = assigneeUserId;
        this.departmentId = departmentId;
        this.refType = refType;
        this.refId = refId;
        this.openRefKey = openRefKey;
        this.dueAt = dueAt;
        this.createdBy = createdBy;
        this.createdAt = now;
        this.updatedAt = now;
        this.version = 0L;
    }
}
