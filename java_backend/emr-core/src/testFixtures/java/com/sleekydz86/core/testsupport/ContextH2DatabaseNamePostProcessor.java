package com.sleekydz86.core.testsupport;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class ContextH2DatabaseNamePostProcessor implements EnvironmentPostProcessor, Ordered {

    public static final String SUFFIX_PROPERTY = "emr.test.h2-suffix";
    static final String SOURCE_NAME = "emrTestContextH2Database";

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("test")) || environment.containsProperty(SUFFIX_PROPERTY)) {
            return;
        }
        environment.getPropertySources().addFirst(
                new MapPropertySource(SOURCE_NAME, Map.of(SUFFIX_PROPERTY, "_ctx" + SEQUENCE.incrementAndGet())));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
