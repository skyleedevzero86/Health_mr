package com.sleekydz86.emrclinical.audit.analytics.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditDailyResponse;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditUserResponse;
import com.sleekydz86.emrclinical.audit.analytics.repository.ReadAuditAnalyticsRepository;
import com.sleekydz86.emrclinical.config.TreatmentClickHouseStatisticsProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@Profile("clickhouse")
@RequiredArgsConstructor
public class ReadAuditAnalyticsService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;

    private final ReadAuditAnalyticsRepository repository;
    private final TreatmentClickHouseStatisticsProperties properties;

    public List<ReadAuditDailyResponse> getDaily(LocalDate startDate, LocalDate endDate) {
        LocalDate end = resolveEnd(endDate);
        LocalDate start = resolveStart(startDate, end);
        validateRange(start, end);
        return repository.findDaily(start, end);
    }

    public List<ReadAuditUserResponse> getTopUsers(LocalDate startDate, LocalDate endDate, Integer limit) {
        LocalDate end = resolveEnd(endDate);
        LocalDate start = resolveStart(startDate, end);
        validateRange(start, end);
        int resolvedLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (resolvedLimit < 1 || resolvedLimit > MAX_LIMIT) {
            throw new ValidationException("limit은 1 이상 " + MAX_LIMIT + " 이하여야 합니다.");
        }
        return repository.findTopUsers(start, end, resolvedLimit);
    }

    private LocalDate resolveEnd(LocalDate endDate) {
        return endDate != null ? endDate : LocalDate.now().minusDays(1);
    }

    private LocalDate resolveStart(LocalDate startDate, LocalDate end) {
        return startDate != null ? startDate : end.minusDays(properties.getDefaultRangeDays() - 1L);
    }

    private void validateRange(LocalDate start, LocalDate end) {
        if (start.isAfter(end)) {
            throw new ValidationException("시작일은 종료일보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > properties.getMaxRangeDays()) {
            throw new ValidationException("조회 기간은 최대 " + properties.getMaxRangeDays() + "일입니다.");
        }
    }
}
