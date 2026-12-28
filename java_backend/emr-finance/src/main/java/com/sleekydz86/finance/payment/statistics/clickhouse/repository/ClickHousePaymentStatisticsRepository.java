package com.sleekydz86.finance.payment.statistics.clickhouse.repository;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentSummaryResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class ClickHousePaymentStatisticsRepository {

    private static final String PAYMENT_SUMMARY_SQL = """
            SELECT
                coalesce(sum(payment_count), 0) AS payment_count,
                coalesce(sum(total_amount), 0) AS total_amount,
                coalesce(sum(unpaid_amount), 0) AS unpaid_amount,
                coalesce(sumIf(p.total_amount, p.payment_status = 'CANCELLED'), 0) AS cancelled_amount
            FROM analytics_payment_daily_r%d p
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            """;

    private static final String PAYMENT_DAILY_SQL = """
            SELECT
                metric_date,
                sum(payment_count) AS payment_count,
                sum(total_amount) AS total_amount,
                sum(unpaid_amount) AS unpaid_amount,
                sumIf(p.total_amount, p.payment_status = 'CANCELLED') AS cancelled_amount
            FROM analytics_payment_daily_r%d p
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            GROUP BY metric_date
            ORDER BY metric_date
            """;

    private static final String PAYMENT_STATUS_SQL = """
            SELECT
                payment_status,
                sum(payment_count) AS payment_count,
                sum(total_amount) AS total_amount,
                sum(unpaid_amount) AS unpaid_amount
            FROM analytics_payment_daily_r%d
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
            GROUP BY payment_status
            ORDER BY total_amount DESC, payment_status ASC
            """;

    private static final String RECEIPT_DAILY_SQL = """
            SELECT
                metric_date,
                sumIf(transaction_count, event = 'COLLECT') AS received_count,
                sumIf(amount, event = 'COLLECT') AS received_amount,
                sumIf(transaction_count, event = 'REFUND') AS refunded_count,
                sumIf(amount, event = 'REFUND') AS refunded_amount,
                sumIf(transaction_count, event = 'ZERO_PAID') AS zero_paid_count
            FROM analytics_payment_transaction_hourly_r%d
            WHERE metric_date BETWEEN :startDate AND :endDate
              AND intt_cd = :inttCd
              AND event IN ('COLLECT', 'REFUND', 'ZERO_PAID')
            GROUP BY metric_date
            ORDER BY metric_date
            """;

    private static final String RECEIPT_UNDATED_SQL = """
            SELECT
                sumIf(transaction_count, event = 'RECORD_MISSING') AS record_missing_count,
                sumIf(transaction_count, event = 'ZERO_PAID_UNDATED') AS zero_paid_undated_count
            FROM analytics_payment_transaction_hourly_r%d
            WHERE metric_date = toDate('1970-01-01')
              AND intt_cd = :inttCd
            """;

    private static final String BASIS = "billed-by-created-date.received-by-transaction-date.v1";

    private final StatisticsDatabase database;

    public StatisticsResult currentResult() {
        return database.paymentResult(BASIS);
    }

    public PaymentReceiptStatisticsResponse getReceipts(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        List<PaymentReceiptStatisticsResponse.Day> days = database.query(RECEIPT_DAILY_SQL.formatted(result.number()), startDate, endDate,
                (rs, rowNum) -> new PaymentReceiptStatisticsResponse.Day(
                        rs.getDate("metric_date").toLocalDate(),
                        getLong(rs, "received_count"),
                        getLong(rs, "received_amount"),
                        getLong(rs, "refunded_count"),
                        getLong(rs, "refunded_amount"),
                        getLong(rs, "zero_paid_count")));
        return database.query(RECEIPT_UNDATED_SQL.formatted(result.number()), startDate, endDate,
                (rs, rowNum) -> new PaymentReceiptStatisticsResponse(
                        days, getLong(rs, "record_missing_count"), getLong(rs, "zero_paid_undated_count"))).getFirst();
    }

    public ClickHousePaymentSummaryResponse getSummary(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        return database.query(
                PAYMENT_SUMMARY_SQL.formatted(result.number()),
                startDate,
                endDate,
                (rs, rowNum) -> ClickHousePaymentSummaryResponse.builder()
                        .paymentCount(getLong(rs, "payment_count"))
                        .totalAmount(getLong(rs, "total_amount"))
                        .unpaidAmount(getLong(rs, "unpaid_amount"))
                        .cancelledAmount(getLong(rs, "cancelled_amount"))
                        .build()).getFirst();
    }

    public List<ClickHouseDailyPaymentStatisticsResponse> getDailyStatistics(
            StatisticsResult result,
            LocalDate startDate,
            LocalDate endDate) {
        return database.query(
                PAYMENT_DAILY_SQL.formatted(result.number()),
                startDate,
                endDate,
                paymentDailyRowMapper());
    }

    public List<ClickHousePaymentStatusStatisticsResponse> getStatusStatistics(
            StatisticsResult result,
            LocalDate startDate,
            LocalDate endDate) {
        return database.query(
                PAYMENT_STATUS_SQL.formatted(result.number()),
                startDate,
                endDate,
                paymentStatusRowMapper());
    }

    private RowMapper<ClickHouseDailyPaymentStatisticsResponse> paymentDailyRowMapper() {
        return (rs, rowNum) -> ClickHouseDailyPaymentStatisticsResponse.builder()
                .metricDate(rs.getDate("metric_date").toLocalDate())
                .paymentCount(getLong(rs, "payment_count"))
                .totalAmount(getLong(rs, "total_amount"))
                .unpaidAmount(getLong(rs, "unpaid_amount"))
                .cancelledAmount(getLong(rs, "cancelled_amount"))
                .build();
    }

    private RowMapper<ClickHousePaymentStatusStatisticsResponse> paymentStatusRowMapper() {
        return (rs, rowNum) -> ClickHousePaymentStatusStatisticsResponse.builder()
                .paymentStatus(rs.getString("payment_status"))
                .paymentCount(getLong(rs, "payment_count"))
                .totalAmount(getLong(rs, "total_amount"))
                .unpaidAmount(getLong(rs, "unpaid_amount"))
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
