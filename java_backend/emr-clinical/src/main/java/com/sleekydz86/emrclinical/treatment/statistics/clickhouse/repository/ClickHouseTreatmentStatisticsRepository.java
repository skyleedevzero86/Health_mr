package com.sleekydz86.emrclinical.treatment.statistics.clickhouse.repository;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.dto.ClickHouseDailyTreatmentStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.dto.ClickHouseTreatmentDepartmentStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.dto.ClickHouseTreatmentSummaryResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class ClickHouseTreatmentStatisticsRepository {

    private static final String TREATMENT_SUMMARY_SQL = """
            SELECT
                coalesce(sum(patient_count), 0) AS visit_patient_count,
                uniqExactMerge(unique_patient_state) AS unique_patient_count,
                coalesce(sum(treatment_count), 0) AS treatment_count,
                coalesce(sum(total_medical_fee), 0) AS total_medical_fee
            FROM analytics_treatment_daily
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            """;

    private static final String TREATMENT_DAILY_SQL = """
            SELECT
                metric_date,
                sum(patient_count) AS visit_patient_count,
                uniqExactMerge(unique_patient_state) AS unique_patient_count,
                sum(treatment_count) AS treatment_count,
                sum(total_medical_fee) AS total_medical_fee
            FROM analytics_treatment_daily
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            GROUP BY metric_date
            ORDER BY metric_date
            """;

    private static final String TREATMENT_DEPARTMENT_SQL = """
            SELECT
                department_name,
                sum(patient_count) AS visit_patient_count,
                uniqExactMerge(unique_patient_state) AS unique_patient_count,
                sum(treatment_count) AS treatment_count,
                sum(total_medical_fee) AS total_medical_fee
            FROM analytics_treatment_daily
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            GROUP BY department_name
            ORDER BY total_medical_fee DESC, department_name ASC
            """;

    private final StatisticsDatabase database;

    public ClickHouseTreatmentSummaryResponse getSummary(LocalDate startDate, LocalDate endDate) {
        return database.query(
                TREATMENT_SUMMARY_SQL,
                startDate,
                endDate,
                (rs, rowNum) -> ClickHouseTreatmentSummaryResponse.builder()
                        .visitPatientCount(getLong(rs, "visit_patient_count"))
                        .uniquePatientCount(getLong(rs, "unique_patient_count"))
                        .treatmentCount(getLong(rs, "treatment_count"))
                        .totalMedicalFee(getLong(rs, "total_medical_fee"))
                        .build()).getFirst();
    }

    public List<ClickHouseDailyTreatmentStatisticsResponse> getDailyStatistics(
            LocalDate startDate,
            LocalDate endDate) {
        return database.query(
                TREATMENT_DAILY_SQL,
                startDate,
                endDate,
                treatmentDailyRowMapper());
    }

    public List<ClickHouseTreatmentDepartmentStatisticsResponse> getDepartmentStatistics(
            LocalDate startDate,
            LocalDate endDate) {
        return database.query(
                TREATMENT_DEPARTMENT_SQL,
                startDate,
                endDate,
                treatmentDepartmentRowMapper());
    }

    private RowMapper<ClickHouseDailyTreatmentStatisticsResponse> treatmentDailyRowMapper() {
        return (rs, rowNum) -> ClickHouseDailyTreatmentStatisticsResponse.builder()
                .metricDate(rs.getDate("metric_date").toLocalDate())
                .visitPatientCount(getLong(rs, "visit_patient_count"))
                .uniquePatientCount(getLong(rs, "unique_patient_count"))
                .treatmentCount(getLong(rs, "treatment_count"))
                .totalMedicalFee(getLong(rs, "total_medical_fee"))
                .build();
    }

    private RowMapper<ClickHouseTreatmentDepartmentStatisticsResponse> treatmentDepartmentRowMapper() {
        return (rs, rowNum) -> ClickHouseTreatmentDepartmentStatisticsResponse.builder()
                .departmentName(rs.getString("department_name"))
                .visitPatientCount(getLong(rs, "visit_patient_count"))
                .uniquePatientCount(getLong(rs, "unique_patient_count"))
                .treatmentCount(getLong(rs, "treatment_count"))
                .totalMedicalFee(getLong(rs, "total_medical_fee"))
                .build();
    }

    private Long getLong(ResultSet resultSet, String columnName) throws SQLException {
        Object value = resultSet.getObject(columnName);
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString());
    }
}
