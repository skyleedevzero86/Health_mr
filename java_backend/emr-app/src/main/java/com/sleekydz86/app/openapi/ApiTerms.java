package com.sleekydz86.app.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

public final class ApiTerms {

    private static final String RESOURCE = "/openapi-terms.properties";

    private final Properties terms;

    private ApiTerms(Properties terms) {
        this.terms = terms;
    }

    public static ApiTerms load() {
        Properties terms = new Properties();
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(ApiTerms.class.getResourceAsStream(RESOURCE)), StandardCharsets.UTF_8)) {
            terms.load(reader);
        } catch (IOException error) {
            throw new UncheckedIOException("API 항목 설명을 읽지 못했습니다.", error);
        }
        return new ApiTerms(terms);
    }

    public void describe(OpenAPI api) {
        if (api.getPaths() != null) {
            api.getPaths().values().stream()
                    .flatMap(path -> path.readOperations().stream())
                    .filter(operation -> operation.getParameters() != null)
                    .flatMap(operation -> operation.getParameters().stream())
                    .filter(parameter -> !isKorean(parameter.getDescription()))
                    .forEach(parameter -> parameter.setDescription(terms.getProperty(parameter.getName(), parameter.getDescription())));
        }
        if (api.getComponents() != null && api.getComponents().getSchemas() != null) {
            api.getComponents().getSchemas().forEach(this::describeProperties);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void describeProperties(String model, Schema schema) {
        Map<String, Schema> properties = schema.getProperties();
        if (properties == null) {
            return;
        }
        properties.forEach((name, property) -> {
            if (!isKorean(property.getDescription())) {
                property.setDescription(terms.getProperty(model + "." + name,
                        terms.getProperty(name, property.getDescription())));
            }
        });
    }

    private static boolean isKorean(String value) {
        return value != null && value.codePoints().anyMatch(letter -> letter >= '가' && letter <= '힣');
    }
}
