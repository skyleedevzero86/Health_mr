package com.sleekydz86.support.task.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.AssigneeCount;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.Count;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.DailyCount;
import com.sleekydz86.support.task.repository.TaskStatisticsRepository;
import com.sleekydz86.support.task.repository.TaskTally;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskStatisticsService {

    public static final int MAX_DAYS = 92;

    private final TaskStatisticsRepository repository;
    private final StatisticsDatabase database;

    public TaskStatisticsResponse statistics(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new ValidationException("조회 기간은 시작일부터 " + MAX_DAYS + "일 이내로 입력해 주세요.");
        }
        StatisticsReflection reflection = database.reflection();
        List<TaskTally> tallies = repository.tallies(from, to);
        List<TaskTally> created = tallies.stream().filter(tally -> !tally.completion()).toList();
        List<TaskTally> completed = tallies.stream().filter(TaskTally::completion).toList();
        List<AssigneeCount> assignees = tallies.stream().filter(tally -> tally.assigneeId() != null)
                .collect(Collectors.groupingBy(TaskTally::assigneeId, TreeMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(entry -> new AssigneeCount(entry.getKey(), entry.getValue().getFirst().assignee(),
                        total(entry.getValue().stream().filter(tally -> !tally.completion()).toList()),
                        total(entry.getValue().stream().filter(TaskTally::completion).toList())))
                .toList();
        List<DailyCount> daily = from.datesUntil(to.plusDays(1))
                .map(day -> new DailyCount(day, total(on(day, created)), total(on(day, completed))))
                .toList();
        return new TaskStatisticsResponse(from, to, total(created), total(completed),
                total(created.stream().filter(tally -> !"DONE".equals(tally.status())).toList()),
                counts(created, TaskTally::status), counts(created, TaskTally::taskType), assignees, daily, reflection);
    }

    private static List<TaskTally> on(LocalDate day, List<TaskTally> tallies) {
        return tallies.stream().filter(tally -> tally.date().equals(day)).toList();
    }

    private static long total(List<TaskTally> tallies) {
        return tallies.stream().mapToLong(TaskTally::count).sum();
    }

    private static List<Count> counts(List<TaskTally> tallies, Function<TaskTally, String> key) {
        return tallies.stream().collect(Collectors.groupingBy(key, TreeMap::new, Collectors.summingLong(TaskTally::count)))
                .entrySet().stream().map(entry -> new Count(entry.getKey(), entry.getValue())).toList();
    }
}
