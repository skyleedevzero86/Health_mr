package com.sleekydz86.finance.payment.statistics.analytics.service;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentSummaryResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;

import java.time.LocalDate;
import java.util.List;

public interface PaymentAnalyticsStatisticsService {

    String getSourceDatabase();

    String getAuditActionType();

    StatisticsResult currentResult();

    ClickHousePaymentSummaryResponse getSummary(StatisticsResult result, LocalDate startDate, LocalDate endDate);

    List<ClickHouseDailyPaymentStatisticsResponse> getDailyStatistics(StatisticsResult result, LocalDate startDate, LocalDate endDate);

    List<ClickHousePaymentStatusStatisticsResponse> getStatusStatistics(StatisticsResult result, LocalDate startDate, LocalDate endDate);

    PaymentReceiptStatisticsResponse getReceipts(StatisticsResult result, LocalDate startDate, LocalDate endDate);

    LocalDate resolveStartDate(LocalDate startDate, LocalDate endDate);

    LocalDate resolveEndDate(LocalDate startDate, LocalDate endDate);
}
