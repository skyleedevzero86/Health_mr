package com.sleekydz86.app.openapi;

import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportSelector;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.AnnotationMetadata;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ApiDocumentSwitch implements ImportSelector, EnvironmentAware {

    private static final Set<String> DEVELOPMENT = Set.of("local", "dev");
    private static final Set<String> COMPANIONS = Set.of("test", "clickhouse", "ai");

    private ConfigurableEnvironment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = (ConfigurableEnvironment) environment;
    }

    @Override
    public String[] selectImports(AnnotationMetadata importingClassMetadata) {
        boolean open = isOpen(environment);
        environment.getPropertySources().addFirst(new MapPropertySource("apiDocumentSwitch",
                Map.of("springdoc.api-docs.enabled", open, "springdoc.swagger-ui.enabled", open)));
        return new String[]{open ? OpenApiConfig.class.getName() : ClosedApiDocumentFilter.class.getName()};
    }

    static boolean isOpen(Environment environment) {
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        return "true".equalsIgnoreCase(environment.getProperty("SWAGGER_ENABLED", "false").trim())
                && profiles.stream().anyMatch(DEVELOPMENT::contains)
                && profiles.stream().allMatch(profile -> DEVELOPMENT.contains(profile) || COMPANIONS.contains(profile));
    }
}
