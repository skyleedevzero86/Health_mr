package com.sleekydz86.core.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@ConfigurationProperties(prefix = "sleekydz86.ai")
public class AiProperties {

    private Duration timeout = Duration.ofSeconds(20);
    private int maxTokens = 600;
    private Credential anthropic = new Credential();
    private Credential openai = new Credential();
    private Map<String, Route> routes = new HashMap<>();
    private Budget budget = new Budget();
    private Resilience resilience = new Resilience();
    private Health health = new Health();
    private Job job = new Job();
    private int minAggregateCount = 20;

    public List<AiProvider> order(AiTask task) {
        Route route = routes.getOrDefault(task.key(), new Route());
        List<AiProvider> order = new ArrayList<>();
        order.add(route.getPrimary());
        if (route.getFallback() != null && route.getFallback() != route.getPrimary()) {
            order.add(route.getFallback());
        }
        int limit = 1 + Math.max(0, resilience.getMaxFallbackSwitches());
        return order.size() > limit ? new ArrayList<>(order.subList(0, limit)) : order;
    }

    public Credential credential(AiProvider provider) {
        return provider == AiProvider.ANTHROPIC ? anthropic : openai;
    }

    @Getter
    @Setter
    public static class Credential {
        private String apiKey;
        private String model;
        private BigDecimal inputWonPerMillionTokens;
        private BigDecimal outputWonPerMillionTokens;

        public boolean isConfigured() {
            return apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank();
        }

        public boolean isPriced() {
            return inputWonPerMillionTokens != null && inputWonPerMillionTokens.signum() > 0
                    && outputWonPerMillionTokens != null && outputWonPerMillionTokens.signum() > 0;
        }
    }

    @Getter
    @Setter
    public static class Route {
        private AiProvider primary = AiProvider.ANTHROPIC;
        private AiProvider fallback = AiProvider.OPENAI;
    }

    @Getter
    @Setter
    public static class Budget {
        private BigDecimal dailyLimitWon = new BigDecimal("1000");
        private BigDecimal monthlyLimitWon = new BigDecimal("20000");
        private double warnRatio = 0.8;
        private String zone = "Asia/Seoul";
        private Duration staleReservation = Duration.ofMinutes(10);
    }

    @Getter
    @Setter
    public static class Resilience {
        private int maxConcurrentCalls = 3;
        private int sameModelRetries = 1;
        private int maxFallbackSwitches = 1;
        private Duration circuitOpenWait = Duration.ofSeconds(60);
        private float failureRateThreshold = 50f;
        private int slidingWindowSize = 10;
        private int minimumNumberOfCalls = 4;
        private int callsPerMinute = 30;
        private Duration retryBackoff = Duration.ofMillis(300);
        private Duration minimumAttemptTime = Duration.ofSeconds(1);
    }

    @Getter
    @Setter
    public static class Health {
        private Duration interval = Duration.ofMinutes(5);
    }

    @Getter
    @Setter
    public static class Job {
        private Duration lease = Duration.ofMinutes(30);
        private int maxAttempts = 3;
    }
}
