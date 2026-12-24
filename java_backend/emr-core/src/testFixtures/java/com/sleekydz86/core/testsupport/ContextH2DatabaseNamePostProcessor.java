package com.sleekydz86.core.testsupport;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ContextH2DatabaseNamePostProcessor implements EnvironmentPostProcessor, Ordered {

    public static final String SUFFIX_PROPERTY = "emr.test.h2-suffix";
    static final String SOURCE_NAME = "emrTestContextH2Database";

    private static final Pattern H2_NAME = Pattern.compile("^(jdbc:h2:mem:)([^;]+)");
    private static final List<String> URL_PROPERTIES = List.of(
            "spring.datasource.url",
            "spring.datasource.mysql.url",
            "spring.datasource.mysql.jdbc-url",
            "spring.datasource.postgresql.url",
            "spring.datasource.postgresql.jdbc-url");

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("test")) || environment.containsProperty(SUFFIX_PROPERTY)) {
            return;
        }
        String suffix = "_ctx" + SEQUENCE.incrementAndGet();
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(SUFFIX_PROPERTY, suffix);
        environment.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, values));
        for (String property : URL_PROPERTIES) {
            String url = environment.getProperty(property);
            if (url != null) {
                String isolated = isolate(url, suffix);
                if (!isolated.equals(url)) {
                    values.put(property, isolated);
                }
            }
        }
    }

    static String isolate(String url, String suffix) {
        Matcher matcher = H2_NAME.matcher(url);
        if (!matcher.find() || matcher.group(2).endsWith(suffix)) {
            return url;
        }
        return matcher.group(1) + matcher.group(2) + suffix + url.substring(matcher.end());
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
