package com.sleekydz86.support.task.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.AssigneeCount;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.Count;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.DailyCount;
import com.sleekydz86.support.task.entity.WorkTaskEntity;
import com.sleekydz86.support.task.repository.WorkTaskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskStatisticsService {

    public static final int MAX_DAYS = 92;
    public static final int MAX_TASKS = 10000;

    private final WorkTaskRepository taskRepository;
    private final StaffStatusService staffStatusService;

    public TaskStatisticsResponse statistics(Long actorId, LocalDate from, LocalDate to) {
        String institution = TenantContext.requireTenantId();
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new ValidationException("조회 기간은 시작일부터 " + MAX_DAYS + "일 이내로 입력해 주세요.");
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        List<WorkTaskEntity> tasks = taskRepository.findActiveBetween(institution, start, end,
                PageRequest.of(0, MAX_TASKS + 1));
        if (tasks.size() > MAX_TASKS) {
            throw new ValidationException("조회 결과가 너무 많습니다. 기간을 줄여 주세요.");
        }
        Map<LocalDate, long[]> daily = new TreeMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            daily.put(day, new long[2]);
        }
        Map<String, Long> byStatus = new TreeMap<>();
        Map<String, Long> byType = new TreeMap<>();
        Map<Long, long[]> byAssignee = new TreeMap<>();
        long created = 0;
        long completed = 0;
        long open = 0;
        for (WorkTaskEntity task : tasks) {
            if (within(task.getCreatedAt(), start, end)) {
                created++;
                daily.get(task.getCreatedAt().toLocalDate())[0]++;
                byStatus.merge(task.getStatus(), 1L, Long::sum);
                byType.merge(task.getTaskType(), 1L, Long::sum);
                if (!"DONE".equals(task.getStatus())) {
                    open++;
                }
                if (task.getAssigneeUserId() != null) {
                    byAssignee.computeIfAbsent(task.getAssigneeUserId(), k -> new long[2])[0]++;
                }
            }
            if (within(task.getCompletedAt(), start, end)) {
                completed++;
                daily.get(task.getCompletedAt().toLocalDate())[1]++;
                if (task.getAssigneeUserId() != null) {
                    byAssignee.computeIfAbsent(task.getAssigneeUserId(), k -> new long[2])[1]++;
                }
            }
        }
        Map<Long, String> names = names(actorId);
        List<AssigneeCount> assignees = new ArrayList<>();
        byAssignee.forEach((userId, counts) ->
                assignees.add(new AssigneeCount(userId, names.get(userId), counts[0], counts[1])));
        return new TaskStatisticsResponse(from, to, created, completed, open, counts(byStatus), counts(byType), assignees,
                daily.entrySet().stream()
                        .map(e -> new DailyCount(e.getKey(), e.getValue()[0], e.getValue()[1]))
                        .toList());
    }

    private Map<Long, String> names(Long actorId) {
        Map<Long, String> names = new HashMap<>();
        try {
            for (StaffStatusResponse status : staffStatusService.getTodayStatuses(actorId)) {
                names.put(status.userId(), status.name());
            }
        } catch (RuntimeException e) {
            log.warn("담당자 이름 조회에 실패해 이름을 생략합니다. 오류 종류={}", e.getClass().getSimpleName());
        }
        return names;
    }

    private static boolean within(LocalDateTime value, LocalDateTime start, LocalDateTime end) {
        return value != null && !value.isBefore(start) && value.isBefore(end);
    }

    private static List<Count> counts(Map<String, Long> source) {
        return source.entrySet().stream().map(e -> new Count(e.getKey(), e.getValue())).toList();
    }
}
