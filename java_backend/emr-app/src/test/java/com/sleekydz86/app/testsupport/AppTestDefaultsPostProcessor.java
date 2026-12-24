package com.sleekydz86.app.testsupport;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;
import java.io.UncheckedIOException;

public class AppTestDefaultsPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String RESOURCE = "app-test-defaults.properties";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("test"))) {
            return;
        }
        try {
            environment.getPropertySources().addLast(new PropertiesPropertySource(
                    "appTestDefaults", PropertiesLoaderUtils.loadProperties(new ClassPathResource(RESOURCE))));
        } catch (IOException e) {
            throw new UncheckedIOException("앱 시험 기본값을 읽지 못했습니다", e);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
