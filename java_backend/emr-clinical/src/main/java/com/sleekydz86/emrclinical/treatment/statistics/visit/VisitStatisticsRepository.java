package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class VisitStatisticsRepository {

    private static final String SQL = """
            SELECT
                %s AS bucket,
                department_name,
                doctor_id,
                doctor_name,
                sum(received) AS received,
                sum(completed) AS completed,
                sum(cancelled) AS cancelled,
                sum(wait_seconds) AS wait_seconds,
                sum(waited) AS waited,
                sum(treatment_seconds) AS treatment_seconds,
                sum(treated) AS treated
            FROM analytics_visit_hourly
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
            GROUP BY bucket, department_name, doctor_id, doctor_name
            """;

    private final StatisticsDatabase database;

    List<VisitTally> tallies(StatisticsRange range) {
        return database.query(SQL.formatted(range.unit().bucket()), range.start(), range.lastDay(),
                (rs, rowNum) -> new VisitTally(
                        rs.getInt("bucket"),
                        rs.getString("department_name"),
                        rs.getLong("doctor_id") == 0 ? null : rs.getLong("doctor_id"),
                        rs.getString("doctor_name"),
                        rs.getLong("received"),
                        rs.getLong("completed"),
                        rs.getLong("cancelled"),
                        rs.getLong("wait_seconds"),
                        rs.getLong("waited"),
                        rs.getLong("treatment_seconds"),
                        rs.getLong("treated")));
    }
}
