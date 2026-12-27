package com.sleekydz86.emrclinical.reservation.service;

import com.sleekydz86.core.file.document.DocumentPeriod;
import com.sleekydz86.emrclinical.reservation.dto.ReservationChangeStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class ReservationChangeStatisticsService {

    private static final String SQL = """
            SELECT
                toString(metric_date) AS day,
                sum(amount) AS total,
                sumIf(amount, type <> 'CANCELLED' AND state = 'CHANGED') AS changed,
                sumIf(amount, type = 'CANCELLED') AS cancelled
            FROM analytics_category_hourly
            WHERE intt_cd = :inttCd
              AND metric_date BETWEEN :startDate AND :endDate
              AND category = 'RESERVATION'
            GROUP BY metric_date
            ORDER BY metric_date
            """;

    private final StatisticsDatabase database;

    public ReservationChangeStatisticsResponse statistics(LocalDate startDate, LocalDate endDate) {
        DocumentPeriod.requireOrder(startDate, endDate);
        StatisticsReflection reflection = database.reflection();
        return new ReservationChangeStatisticsResponse(database.query(SQL, startDate, endDate,
                (rs, rowNum) -> new ReservationChangeStatisticsResponse.Day(LocalDate.parse(rs.getString("day")),
                        rs.getLong("total"), rs.getLong("changed"), rs.getLong("cancelled"))), reflection);
    }
}
