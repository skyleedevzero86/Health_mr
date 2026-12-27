package com.sleekydz86.support.task.repository;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class TaskStatisticsRepository {

    private static final String SQL = """
            SELECT
                toString(metric_date) AS day,
                event,
                task_type,
                status,
                assignee_id,
                assignee_name,
                sum(amount) AS counted
            FROM analytics_task_daily
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
            GROUP BY day, event, task_type, status, assignee_id, assignee_name
            """;

    private final StatisticsDatabase database;

    public List<TaskTally> tallies(LocalDate from, LocalDate to) {
        return database.query(SQL, from, to, (rs, rowNum) -> new TaskTally(
                LocalDate.parse(rs.getString("day")),
                "COMPLETED".equals(rs.getString("event")),
                rs.getString("task_type"),
                rs.getString("status"),
                rs.getLong("assignee_id") == 0 ? null : rs.getLong("assignee_id"),
                rs.getString("assignee_name").isEmpty() ? null : rs.getString("assignee_name"),
                rs.getLong("counted")));
    }
}
