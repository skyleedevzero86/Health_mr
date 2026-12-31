package com.sleekydz86.app;

import io.micrometer.core.instrument.Timer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RequestTimeHistogramTest {

    @Test
    @DisplayName("요청 시간만 정해 둔 구간으로 세고 다른 시간 지표는 그대로 둔다")
    void countsOnlyRequestTimes() {
        // given
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        registry.config().meterFilter(new RequestTimeHistogram());

        // when
        Timer requests = registry.timer("http.server.requests", "uri", "/api/users");
        requests.record(Duration.ofMillis(80));
        requests.record(Duration.ofMillis(700));
        registry.timer("other.work").record(Duration.ofMillis(80));
        String scraped = registry.scrape();

        // then
        assertThat(scraped).contains("http_server_requests_seconds_bucket{uri=\"/api/users\",le=\"0.075\"} 0")
                .contains("http_server_requests_seconds_bucket{uri=\"/api/users\",le=\"0.1\"} 1")
                .contains("http_server_requests_seconds_bucket{uri=\"/api/users\",le=\"0.75\"} 2")
                .contains("http_server_requests_seconds_bucket{uri=\"/api/users\",le=\"+Inf\"} 2")
                .doesNotContain("other_work_seconds_bucket");
    }
}
