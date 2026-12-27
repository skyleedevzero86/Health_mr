package com.sleekydz86.support.statistics.category;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class CategoryStatisticsRepository {

    private static final String DEPARTMENT_SQL = """
            SELECT %s AS bucket, department_name AS type, sum(received) AS counted
            FROM analytics_visit_hourly
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
            GROUP BY bucket, type
            """;
    private static final String CATEGORY_SQL = """
            SELECT %s AS bucket, type, sum(amount) AS counted
            FROM analytics_category_hourly
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
              AND category = '%s'
              AND state <> 'CANCELLED'
            GROUP BY bucket, type
            """;

    private final StatisticsDatabase database;

    List<CategoryTally> tallies(StatisticsCategory category, StatisticsRange range) {
        String bucket = range.unit().bucket();
        return database.query(
                category == StatisticsCategory.DEPARTMENT ? DEPARTMENT_SQL.formatted(bucket) : CATEGORY_SQL.formatted(bucket, category),
                range.start(), range.lastDay(),
                (rs, rowNum) -> new CategoryTally(rs.getInt("bucket"), rs.getString("type"), rs.getLong("counted")));
    }
}
