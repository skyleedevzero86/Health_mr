package com.sleekydz86.support.task.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.service.DepartmentService;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.task.dto.TaskDtos.ChangeRequest;
import com.sleekydz86.support.task.dto.TaskDtos.CreateRequest;
import com.sleekydz86.support.task.dto.TaskDtos.HistoryResponse;
import com.sleekydz86.support.task.dto.TaskDtos.TaskDetailResponse;
import com.sleekydz86.support.task.dto.TaskDtos.TaskResponse;
import com.sleekydz86.support.task.dto.TaskDtos.TaskSummaryResponse;
import com.sleekydz86.support.task.entity.WorkTaskEntity;
import com.sleekydz86.support.task.entity.WorkTaskHistoryEntity;
import com.sleekydz86.support.task.repository.WorkTaskHistoryRepository;
import com.sleekydz86.support.task.repository.WorkTaskRepository;
import com.sleekydz86.support.task.type.TaskAction;
import com.sleekydz86.support.task.type.TaskPriority;
import com.sleekydz86.support.task.type.TaskStatus;
import com.sleekydz86.support.task.type.TaskType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkTaskService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_REASON = 200;
    public static final int MAX_TITLE = 200;
    public static final int MAX_DESCRIPTION = 1000;
    private static final int MAX_REF_KEY = 120;

    public enum Scope { MINE, DEPARTMENT, UNASSIGNED, OPEN, ALL }

    private final WorkTaskRepository taskRepository;
    private final WorkTaskHistoryRepository historyRepository;
    private final UserService userService;
    private final DepartmentService departmentService;
    private final StaffStatusService staffStatusService;
    private final AuditService auditService;
    private final NotificationPublisher notificationPublisher;

    @Transactional
    public TaskResponse create(Long actorId, CreateRequest request) {
        String institution = TenantContext.requireTenantId();
        TaskType type = parseEnum(TaskType.class, request.taskType(), "업무 유형");
        TaskPriority priority = request.priority() == null || request.priority().isBlank()
                ? TaskPriority.NORMAL : parseEnum(TaskPriority.class, request.priority(), "우선순위");
        String title = requireText(request.title(), MAX_TITLE, "제목");
        String description = optionalText(request.description(), MAX_DESCRIPTION, "설명");
        boolean hasRefType = request.refType() != null && !request.refType().isBlank();
        boolean hasRefId = request.refId() != null && !request.refId().isBlank();
        if (hasRefType != hasRefId) {
            throw new ValidationException("관련 업무 종류와 번호는 함께 입력해야 합니다.");
        }
        String refKey = null;
        if (hasRefType) {
            refKey = type.name() + ":" + request.refType().trim() + ":" + request.refId().trim();
            if (refKey.length() > MAX_REF_KEY) {
                throw new ValidationException("관련 업무 정보가 너무 깁니다.");
            }
        }
        if (request.assigneeUserId() != null) {
            requireAssignable(request.assigneeUserId());
        }
        if (request.departmentId() != null) {
            departmentService.getDepartmentById(request.departmentId());
        }
        LocalDateTime now = LocalDateTime.now();
        TaskStatus status = request.assigneeUserId() != null ? TaskStatus.ASSIGNED : TaskStatus.UNASSIGNED;
        WorkTaskEntity task = WorkTaskEntity.builder()
                .inttCd(institution).taskType(type.name()).title(title).description(description)
                .priority(priority.name()).status(status.name()).assigneeUserId(request.assigneeUserId())
                .departmentId(request.departmentId())
                .refType(hasRefType ? request.refType().trim() : null)
                .refId(hasRefId ? request.refId().trim() : null)
                .openRefKey(refKey).dueAt(request.dueAt()).createdBy(actorId).now(now).build();
        try {
            task = taskRepository.saveAndFlush(task);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("같은 관련 업무로 처리 중인 업무가 이미 있습니다.");
        }
        appendHistory(task, TaskAction.CREATE, null, status, null, request.assigneeUserId(), null, actorId, now);
        if (request.assigneeUserId() != null && !request.assigneeUserId().equals(actorId)) {
            notifyUser(institution, request.assigneeUserId(), NotificationType.TASK_ASSIGNED, "업무 배정",
                    "업무 번호 " + task.getTaskId() + " 이 배정되었습니다.", task.getTaskId(), 0L);
        }
        return toResponses(actorId, List.of(task)).get(0);
    }

    @Transactional(readOnly = true)
    public Page<TaskResponse> list(Long actorId, Scope scope, String status, String priority, String type,
                                   boolean overdueOnly, int page, int size) {
        String institution = TenantContext.requireTenantId();
        String statusName = blankToNull(status) == null ? null : parseEnum(TaskStatus.class, status, "상태").name();
        String priorityName = blankToNull(priority) == null ? null : parseEnum(TaskPriority.class, priority, "우선순위").name();
        String typeName = blankToNull(type) == null ? null : parseEnum(TaskType.class, type, "업무 유형").name();
        Scope effective = scope == null ? Scope.OPEN : scope;
        Long assignee = null;
        Long department = null;
        boolean unassignedOnly = false;
        boolean openOnly = false;
        switch (effective) {
            case MINE -> {
                assignee = actorId;
                openOnly = statusName == null;
            }
            case DEPARTMENT -> {
                UserEntity me = userService.getUserInInstitution(actorId);
                if (me.getDepartment() == null) {
                    return Page.empty();
                }
                department = me.getDepartment().getId();
                openOnly = statusName == null;
            }
            case UNASSIGNED -> unassignedOnly = true;
            case OPEN -> openOnly = statusName == null;
            default -> {
            }
        }
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        LocalDateTime now = LocalDateTime.now();
        Page<WorkTaskEntity> result = taskRepository.search(institution, statusName, priorityName, typeName, assignee,
                department, unassignedOnly, openOnly, overdueOnly ? now : null,
                PageRequest.of(Math.max(page, 0), safeSize));
        return new PageImpl<>(toResponses(actorId, result.getContent()), result.getPageable(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public TaskDetailResponse get(Long actorId, Long taskId) {
        String institution = TenantContext.requireTenantId();
        WorkTaskEntity task = load(taskId, institution);
        List<HistoryResponse> history = historyRepository.findByTask(taskId, institution).stream()
                .map(HistoryResponse::from).toList();
        return new TaskDetailResponse(toResponses(actorId, List.of(task)).get(0), history);
    }

    @Transactional(readOnly = true)
    public TaskSummaryResponse summary(Long actorId) {
        String institution = TenantContext.requireTenantId();
        LocalDateTime now = LocalDateTime.now();
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : taskRepository.countByStatus(institution)) {
            counts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        long mine = taskRepository.search(institution, null, null, null, actorId, null, false, true, null,
                PageRequest.of(0, 1)).getTotalElements();
        return new TaskSummaryResponse(counts.getOrDefault("UNASSIGNED", 0L), counts.getOrDefault("ASSIGNED", 0L),
                counts.getOrDefault("IN_PROGRESS", 0L), counts.getOrDefault("ON_HOLD", 0L),
                counts.getOrDefault("DONE", 0L), taskRepository.countOverdue(institution, now), mine, now);
    }

    @Transactional
    public TaskResponse assign(Long actorId, Long taskId, ChangeRequest request) {
        Long target = request.assigneeUserId() != null ? request.assigneeUserId() : actorId;
        requireAssignable(target);
        return transition(actorId, taskId, request.version(), TaskAction.ASSIGN, Set.of(TaskStatus.UNASSIGNED),
                TaskStatus.ASSIGNED, target, null, false, false, task -> {
                    boolean creator = actorId.equals(task.getCreatedBy());
                    if (!creator && !target.equals(actorId)) {
                        throw new ForbiddenException("다른 직원에게 배정하려면 업무를 등록한 직원이어야 합니다.");
                    }
                    if (!creator && task.getDepartmentId() != null) {
                        UserEntity me = userService.getUserInInstitution(actorId);
                        if (me.getDepartment() == null || !task.getDepartmentId().equals(me.getDepartment().getId())) {
                            throw new ForbiddenException("담당 부서가 다른 업무는 가져갈 수 없습니다.");
                        }
                    }
                });
    }

    @Transactional
    public TaskResponse handover(Long actorId, Long taskId, ChangeRequest request) {
        String reason = requireText(request.reason(), MAX_REASON, "인수인계 사유");
        if (request.assigneeUserId() == null) {
            throw new ValidationException("새 담당자를 지정해 주세요.");
        }
        requireAssignable(request.assigneeUserId());
        return transition(actorId, taskId, request.version(), TaskAction.HANDOVER,
                Set.of(TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS, TaskStatus.ON_HOLD), TaskStatus.ASSIGNED,
                request.assigneeUserId(), reason, true, false, task -> {
                    requireAssigneeOrCreator(actorId, task);
                    if (request.assigneeUserId().equals(task.getAssigneeUserId())) {
                        throw new BusinessException("현재 담당자와 같은 직원에게는 인수인계할 수 없습니다.");
                    }
                });
    }

    @Transactional
    public TaskResponse unassign(Long actorId, Long taskId, ChangeRequest request) {
        String reason = requireText(request.reason(), MAX_REASON, "배정 해제 사유");
        return transition(actorId, taskId, request.version(), TaskAction.UNASSIGN,
                Set.of(TaskStatus.ASSIGNED, TaskStatus.ON_HOLD), TaskStatus.UNASSIGNED, null, reason, true, false,
                task -> requireAssigneeOrCreator(actorId, task));
    }

    @Transactional
    public TaskResponse start(Long actorId, Long taskId, ChangeRequest request) {
        return transition(actorId, taskId, request.version(), TaskAction.START, Set.of(TaskStatus.ASSIGNED),
                TaskStatus.IN_PROGRESS, null, null, false, true, task -> requireAssignee(actorId, task));
    }

    @Transactional
    public TaskResponse hold(Long actorId, Long taskId, ChangeRequest request) {
        String reason = requireText(request.reason(), MAX_REASON, "보류 사유");
        return transition(actorId, taskId, request.version(), TaskAction.HOLD,
                Set.of(TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS), TaskStatus.ON_HOLD, null, reason, false, true,
                task -> requireAssignee(actorId, task));
    }

    @Transactional
    public TaskResponse resume(Long actorId, Long taskId, ChangeRequest request) {
        return transition(actorId, taskId, request.version(), TaskAction.RESUME, Set.of(TaskStatus.ON_HOLD),
                TaskStatus.ASSIGNED, null, null, false, true, task -> requireAssignee(actorId, task));
    }

    @Transactional
    public TaskResponse complete(Long actorId, Long taskId, ChangeRequest request) {
        String institution = TenantContext.requireTenantId();
        Long version = requireVersion(request.version());
        String memo = optionalText(request.reason(), MAX_REASON, "완료 메모");
        WorkTaskEntity task = load(taskId, institution);
        requireAssignee(actorId, task);
        requireStatus(task, Set.of(TaskStatus.IN_PROGRESS));
        LocalDateTime now = LocalDateTime.now();
        if (taskRepository.complete(taskId, institution, version, now) == 0) {
            throw conflictOrInvalid(taskId, institution, version);
        }
        WorkTaskEntity after = load(taskId, institution);
        appendHistory(after, TaskAction.COMPLETE, TaskStatus.IN_PROGRESS, TaskStatus.DONE, task.getAssigneeUserId(),
                task.getAssigneeUserId(), memo, actorId, now);
        if (task.getCreatedBy() != null && !task.getCreatedBy().equals(actorId)) {
            notifyUser(institution, task.getCreatedBy(), NotificationType.TASK_COMPLETED, "업무 완료",
                    "업무 번호 " + taskId + " 이 완료되었습니다.", taskId, after.getVersion());
        }
        return toResponses(actorId, List.of(after)).get(0);
    }

    @Transactional
    public TaskResponse changePriority(Long actorId, Long taskId, ChangeRequest request) {
        String institution = TenantContext.requireTenantId();
        Long version = requireVersion(request.version());
        TaskPriority priority = parseEnum(TaskPriority.class, request.priority(), "우선순위");
        WorkTaskEntity task = load(taskId, institution);
        requireAssigneeOrCreator(actorId, task);
        if (TaskStatus.DONE.name().equals(task.getStatus())) {
            throw new BusinessException("완료된 업무의 우선순위는 바꿀 수 없습니다.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (taskRepository.changePriority(taskId, institution, version, priority.name(), now) == 0) {
            throw conflictOrInvalid(taskId, institution, version);
        }
        WorkTaskEntity after = load(taskId, institution);
        TaskStatus current = TaskStatus.valueOf(task.getStatus());
        appendHistory(after, TaskAction.PRIORITY, current, current, task.getAssigneeUserId(), task.getAssigneeUserId(),
                optionalText(request.reason(), MAX_REASON, "사유"), actorId, now);
        return toResponses(actorId, List.of(after)).get(0);
    }

    private TaskResponse transition(Long actorId, Long taskId, Long version, TaskAction action, Set<TaskStatus> from,
                                    TaskStatus to, Long newAssignee, String reason, boolean audited,
                                    boolean keepAssignee, Consumer<WorkTaskEntity> permission) {
        String institution = TenantContext.requireTenantId();
        Long expected = requireVersion(version);
        WorkTaskEntity task = load(taskId, institution);
        permission.accept(task);
        requireStatus(task, from);
        Long assigneeAfter = keepAssignee ? task.getAssigneeUserId() : newAssignee;
        LocalDateTime now = LocalDateTime.now();
        int updated = taskRepository.transition(taskId, institution, expected,
                from.stream().map(Enum::name).collect(Collectors.toSet()), to.name(), assigneeAfter, now);
        if (updated == 0) {
            throw conflictOrInvalid(taskId, institution, expected);
        }
        WorkTaskEntity after = load(taskId, institution);
        appendHistory(after, action, TaskStatus.valueOf(task.getStatus()), to, task.getAssigneeUserId(), assigneeAfter,
                reason, actorId, now);
        if (audited) {
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("assignee", task.getAssigneeUserId());
            before.put("status", task.getStatus());
            Map<String, Object> afterData = new LinkedHashMap<>();
            afterData.put("assignee", assigneeAfter);
            afterData.put("status", to.name());
            auditService.logAudit(actorId, "WORK_TASK_" + action.name(), "WorkTask", String.valueOf(taskId),
                    before, afterData, null, null, "SUCCESS");
        }
        if ((action == TaskAction.ASSIGN || action == TaskAction.HANDOVER)
                && assigneeAfter != null && !assigneeAfter.equals(actorId)) {
            notifyUser(institution, assigneeAfter, NotificationType.TASK_ASSIGNED, "업무 배정",
                    "업무 번호 " + taskId + " 이 배정되었습니다.", taskId, after.getVersion());
        }
        if (action == TaskAction.HANDOVER && task.getAssigneeUserId() != null
                && !task.getAssigneeUserId().equals(actorId)) {
            notifyUser(institution, task.getAssigneeUserId(), NotificationType.TASK_HANDOVER, "업무 인수인계",
                    "업무 번호 " + taskId + " 이 다른 직원에게 인수인계되었습니다.", taskId, after.getVersion());
        }
        return toResponses(actorId, List.of(after)).get(0);
    }

    private RuntimeException conflictOrInvalid(Long taskId, String institution, Long expectedVersion) {
        WorkTaskEntity current = taskRepository.findOwned(taskId, institution).orElse(null);
        if (current == null) {
            return new NotFoundException("업무를 찾을 수 없습니다.");
        }
        if (!expectedVersion.equals(current.getVersion())) {
            return new DuplicateException("다른 사용자가 먼저 변경했습니다. 최신 상태를 다시 조회해 주세요.");
        }
        return new BusinessException("현재 상태에서는 처리할 수 없는 동작입니다.");
    }

    private WorkTaskEntity load(Long taskId, String institution) {
        return taskRepository.findOwned(taskId, institution)
                .orElseThrow(() -> new NotFoundException("업무를 찾을 수 없습니다."));
    }

    private void requireStatus(WorkTaskEntity task, Set<TaskStatus> allowed) {
        if (!allowed.contains(TaskStatus.valueOf(task.getStatus()))) {
            throw new BusinessException("현재 상태에서는 처리할 수 없는 동작입니다.");
        }
    }

    private void requireAssignee(Long actorId, WorkTaskEntity task) {
        if (task.getAssigneeUserId() == null || !task.getAssigneeUserId().equals(actorId)) {
            throw new ForbiddenException("담당자만 처리할 수 있습니다.");
        }
    }

    private void requireAssigneeOrCreator(Long actorId, WorkTaskEntity task) {
        boolean assignee = task.getAssigneeUserId() != null && task.getAssigneeUserId().equals(actorId);
        boolean creator = task.getCreatedBy() != null && task.getCreatedBy().equals(actorId);
        if (!assignee && !creator) {
            throw new ForbiddenException("담당자 또는 등록한 직원만 처리할 수 있습니다.");
        }
    }

    private Long requireVersion(Long version) {
        if (version == null) {
            throw new ValidationException("업무 버전은 필수입니다. 최신 상태를 조회한 뒤 다시 시도해 주세요.");
        }
        return version;
    }

    private void requireAssignable(Long userId) {
        UserEntity user = userService.getUserInInstitution(userId);
        if (user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new BusinessException("사용할 수 없는 계정에는 업무를 배정할 수 없습니다.");
        }
    }

    private void appendHistory(WorkTaskEntity task, TaskAction action, TaskStatus from, TaskStatus to,
                               Long fromAssignee, Long toAssignee, String reason, Long actorId, LocalDateTime now) {
        historyRepository.save(WorkTaskHistoryEntity.builder()
                .taskId(task.getTaskId()).inttCd(task.getInttCd()).action(action.name())
                .fromStatus(from == null ? null : from.name()).toStatus(to.name())
                .fromAssignee(fromAssignee).toAssignee(toAssignee).reason(reason)
                .actorUserId(actorId).createdAt(now).build());
    }

    private void notifyUser(String institution, Long userId, NotificationType type, String title, String body,
                            Long taskId, Long version) {
        notificationPublisher.publish(new NotificationDraft(institution, Set.of(), List.of(userId), type, title, body,
                "TASK", String.valueOf(taskId), "TASK:" + taskId + ":" + version + ":" + type.name()));
    }

    private List<TaskResponse> toResponses(Long actorId, List<WorkTaskEntity> tasks) {
        Map<Long, StaffStatusResponse> statuses = new HashMap<>();
        try {
            for (StaffStatusResponse s : staffStatusService.getTodayStatuses(actorId)) {
                statuses.put(s.userId(), s);
            }
        } catch (RuntimeException e) {
            log.warn("담당자 근무 상태 조회에 실패해 상태 표시를 생략합니다", e);
        }
        Map<Long, String> departmentNames = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        return tasks.stream().map(t -> {
            StaffStatusResponse s = t.getAssigneeUserId() == null ? null : statuses.get(t.getAssigneeUserId());
            String departmentName = null;
            if (t.getDepartmentId() != null) {
                departmentName = departmentNames.computeIfAbsent(t.getDepartmentId(), id -> {
                    try {
                        return departmentService.getDepartmentById(id).getName();
                    } catch (RuntimeException e) {
                        return null;
                    }
                });
            }
            return TaskResponse.of(t, s == null ? null : s.name(), s == null ? null : s.status(),
                    s == null ? null : s.statusLabel(), s == null ? null : s.available(), departmentName, now);
        }).toList();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String label) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(label + "은(는) 필수입니다.");
        }
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException e) {
            throw new ValidationException("알 수 없는 " + label + "입니다.");
        }
    }

    private static String requireText(String value, int max, String label) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(label + "은(는) 필수입니다.");
        }
        return optionalText(value, max, label);
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new ValidationException(label + "은(는) " + max + "자 이하여야 합니다.");
        }
        return trimmed;
    }
}
