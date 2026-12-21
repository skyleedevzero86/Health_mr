package com.sleekydz86.support.task.dto;

import com.sleekydz86.support.task.entity.WorkTaskEntity;
import com.sleekydz86.support.task.entity.WorkTaskHistoryEntity;

import java.time.LocalDateTime;
import java.util.List;

public final class TaskDtos {

    private TaskDtos() {
    }

    public record CreateRequest(String taskType, String title, String description, String priority,
                                Long assigneeUserId, Long departmentId, String refType, String refId,
                                LocalDateTime dueAt) {
    }

    public record ChangeRequest(Long version, Long assigneeUserId, String reason, String priority) {
    }

    public record TaskResponse(Long taskId, String taskType, String title, String description, String priority,
                               String status, Long assigneeUserId, String assigneeName, String assigneeStatus,
                               String assigneeStatusLabel, Boolean assigneeAvailable, Long departmentId,
                               String departmentName, String refType, String refId, LocalDateTime dueAt,
                               boolean overdue, Long createdBy, LocalDateTime createdAt, LocalDateTime updatedAt,
                               LocalDateTime completedAt, Long version) {

        public static TaskResponse of(WorkTaskEntity t, String assigneeName, String statusCode, String statusLabel,
                                      Boolean available, String departmentName, LocalDateTime now) {
            boolean overdue = t.getDueAt() != null && !"DONE".equals(t.getStatus()) && t.getDueAt().isBefore(now);
            return new TaskResponse(t.getTaskId(), t.getTaskType(), t.getTitle(), t.getDescription(), t.getPriority(),
                    t.getStatus(), t.getAssigneeUserId(), assigneeName, statusCode, statusLabel, available,
                    t.getDepartmentId(), departmentName, t.getRefType(), t.getRefId(), t.getDueAt(), overdue,
                    t.getCreatedBy(), t.getCreatedAt(), t.getUpdatedAt(), t.getCompletedAt(), t.getVersion());
        }
    }

    public record HistoryResponse(Long historyId, String action, String fromStatus, String toStatus,
                                  Long fromAssignee, Long toAssignee, String reason, Long actorUserId,
                                  LocalDateTime createdAt) {

        public static HistoryResponse from(WorkTaskHistoryEntity h) {
            return new HistoryResponse(h.getHistoryId(), h.getAction(), h.getFromStatus(), h.getToStatus(),
                    h.getFromAssignee(), h.getToAssignee(), h.getReason(), h.getActorUserId(), h.getCreatedAt());
        }
    }

    public record TaskDetailResponse(TaskResponse task, List<HistoryResponse> history) {
    }

    public record TaskSummaryResponse(long unassigned, long assigned, long inProgress, long onHold, long done,
                                      long overdue, long mineOpen, LocalDateTime asOf) {
    }
}
