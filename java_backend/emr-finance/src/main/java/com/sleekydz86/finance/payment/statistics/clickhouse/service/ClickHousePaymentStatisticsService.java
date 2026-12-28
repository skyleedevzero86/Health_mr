package com.sleekydz86.finance.payment.statistics.clickhouse.service;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResult;
import com.sleekydz86.finance.config.PaymentClickHouseStatisticsProperties;
import com.sleekydz86.finance.payment.statistics.analytics.service.PaymentAnalyticsStatisticsService;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentSummaryResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.repository.ClickHousePaymentStatisticsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ClickHousePaymentStatisticsService implements PaymentAnalyticsStatisticsService {

    private static final String INVALID_RANGE_MESSAGE =
            "\uC2DC\uC791\uC77C\uC740 \uC885\uB8CC\uC77C\uBCF4\uB2E4 \uB2A6\uC744 \uC218 \uC5C6\uC2B5\uB2C8\uB2E4.";
    private static final String RANGE_LIMIT_PREFIX =
            "\uC870\uD68C \uAE30\uAC04\uC740 \uCD5C\uB300 ";
    private static final String RANGE_LIMIT_SUFFIX =
            "\uC77C\uAE4C\uC9C0 \uAC00\uB2A5\uD569\uB2C8\uB2E4.";

    private final ClickHousePaymentStatisticsRepository clickHousePaymentStatisticsRepository;
    private final PaymentClickHouseStatisticsProperties clickHouseStatisticsProperties;

    @Override
    public String getSourceDatabase() {
        return "CLICKHOUSE";
    }

    @Override
    public String getAuditActionType() {
        return "CLICKHOUSE_USAGE";
    }

    @Override
    public StatisticsResult currentResult() {
        return clickHousePaymentStatisticsRepository.currentResult();
    }

    @Override
    public ClickHousePaymentSummaryResponse getSummary(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        DateRange dateRange = resolveDateRange(startDate, endDate);
        return clickHousePaymentStatisticsRepository.getSummary(result, dateRange.startDate(), dateRange.endDate());
    }

    @Override
    public List<ClickHouseDailyPaymentStatisticsResponse> getDailyStatistics(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        DateRange dateRange = resolveDateRange(startDate, endDate);
        return clickHousePaymentStatisticsRepository.getDailyStatistics(result, dateRange.startDate(), dateRange.endDate());
    }

    @Override
    public List<ClickHousePaymentStatusStatisticsResponse> getStatusStatistics(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        DateRange dateRange = resolveDateRange(startDate, endDate);
        return clickHousePaymentStatisticsRepository.getStatusStatistics(result, dateRange.startDate(), dateRange.endDate());
    }

    @Override
    public PaymentReceiptStatisticsResponse getReceipts(StatisticsResult result, LocalDate startDate, LocalDate endDate) {
        DateRange dateRange = resolveDateRange(startDate, endDate);
        return clickHousePaymentStatisticsRepository.getReceipts(result, dateRange.startDate(), dateRange.endDate());
    }

    @Override
    public LocalDate resolveStartDate(LocalDate startDate, LocalDate endDate) {
        return resolveDateRange(startDate, endDate).startDate();
    }

    @Override
    public LocalDate resolveEndDate(LocalDate startDate, LocalDate endDate) {
        return resolveDateRange(startDate, endDate).endDate();
    }

    private DateRange resolveDateRange(LocalDate startDate, LocalDate endDate) {
        LocalDate resolvedEndDate = endDate != null ? endDate : LocalDate.now();
        LocalDate resolvedStartDate = startDate != null
                ? startDate
                : resolvedEndDate.minusDays(Math.max(clickHouseStatisticsProperties.getDefaultRangeDays(), 1) - 1L);

        if (resolvedStartDate.isAfter(resolvedEndDate)) {
            throw new BaseException(ErrorCode.BAD_REQUEST, INVALID_RANGE_MESSAGE);
        }

        long totalDays = ChronoUnit.DAYS.between(resolvedStartDate, resolvedEndDate) + 1;
        if (totalDays > clickHouseStatisticsProperties.getMaxRangeDays()) {
            throw new BaseException(
                    ErrorCode.BAD_REQUEST,
                    RANGE_LIMIT_PREFIX + clickHouseStatisticsProperties.getMaxRangeDays() + RANGE_LIMIT_SUFFIX);
        }

        return new DateRange(resolvedStartDate, resolvedEndDate);
    }

    private record DateRange(LocalDate startDate, LocalDate endDate) {
    }
}
