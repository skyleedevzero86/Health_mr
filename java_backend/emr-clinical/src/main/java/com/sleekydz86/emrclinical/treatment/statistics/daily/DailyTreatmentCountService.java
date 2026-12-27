package com.sleekydz86.emrclinical.treatment.statistics.daily;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class DailyTreatmentCountService {

    private static final String SQL = """
            SELECT
                sum(amount) AS total,
                sumIf(amount, state = 'PENDING') AS pending,
                sumIf(amount, state = 'IN_PROGRESS') AS in_progress,
                sumIf(amount, state = 'COMPLETED') AS completed,
                sumIf(amount, state = 'CANCELLED') AS cancelled
            FROM analytics_category_hourly
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
              AND category = 'TREATMENT_TYPE'
            """;

    private final StatisticsDatabase database;

    public DailyTreatmentCountResponse count(LocalDate date) {
        if (date == null) {
            throw new ValidationException("날짜를 입력해 주세요.");
        }
        StatisticsReflection reflection = database.reflection();
        return database.query(SQL, date, date, (rs, rowNum) -> new DailyTreatmentCountResponse(date, rs.getLong("total"),
                rs.getLong("pending"), rs.getLong("in_progress"), rs.getLong("completed"), rs.getLong("cancelled"), reflection)).getFirst();
    }
}
