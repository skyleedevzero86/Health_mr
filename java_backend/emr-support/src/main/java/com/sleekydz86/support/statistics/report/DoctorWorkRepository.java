package com.sleekydz86.support.statistics.report;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class DoctorWorkRepository {

    private static final String SQL = """
            SELECT
                doctor_id,
                any(doctor_name) AS name,
                count() AS days,
                toString(min(first_started)) AS started,
                toString(argMax(tuple(finished), last_started).1) AS finished
            FROM analytics_doctor_work_daily
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
            GROUP BY doctor_id
            """;

    private final StatisticsDatabase database;

    List<DoctorWork> find(StatisticsRange range) {
        return database.query(SQL, range.start(), range.lastDay(),
                (rs, rowNum) -> new DoctorWork(rs.getLong("doctor_id"), rs.getString("name"), rs.getLong("days"),
                        time(rs.getString("started")), time(rs.getString("finished"))));
    }

    private static LocalDateTime time(String value) {
        return value == null ? null : LocalDateTime.parse(value.replace(' ', 'T'));
    }
}
