package com.sleekydz86.finance.payment.statistics.web;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDeadline;
import com.sleekydz86.finance.config.PaymentClickHouseStatisticsProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class PaymentStatisticsDeadlineFilter extends OncePerRequestFilter {

    private static final List<PathPattern> PATHS = Stream.of("/api/payment/analytics/**", "/api/payment/statistics/clickhouse/**")
            .map(PathPatternParser.defaultInstance::parse)
            .toList();

    private final PaymentClickHouseStatisticsProperties properties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        PathContainer path = ServletRequestPathUtils.parse(request).pathWithinApplication();
        return PATHS.stream().noneMatch(pattern -> pattern.matches(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        StatisticsDeadline.start(properties.getRequestLimit());
        try {
            chain.doFilter(request, response);
        } finally {
            StatisticsDeadline.clear();
        }
    }
}
