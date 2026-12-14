package com.sleekydz86.core.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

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

    public List<AiProvider> order(AiTask task) {
        Route route = routes.getOrDefault(task.key(), new Route());
        List<AiProvider> order = new ArrayList<>();
        order.add(route.getPrimary());
        if (route.getFallback() != null && route.getFallback() != route.getPrimary()) {
            order.add(route.getFallback());
        }
        return order;
    }

    @Getter
    @Setter
    public static class Credential {
        private String apiKey;
        private String model;

        public boolean isConfigured() {
            return apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank();
        }
    }

    @Getter
    @Setter
    public static class Route {
        private AiProvider primary = AiProvider.ANTHROPIC;
        private AiProvider fallback = AiProvider.OPENAI;
    }
}
