package com.sleekydz86.app.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.common.annotation.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Parameter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, ApiDocumentHttpTest.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "SWAGGER_ENABLED=true"})
@ActiveProfiles("test")
@DisplayName("켠 상태에서 실제로 만들어진 API 문서")
class ApiDocumentHttpTest {

    private static final String KOREAN = "(?s).*[가-힣].*";

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private JsonNode document;

    @TestConfiguration
    static class RedisMocks {
        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return Mockito.mock(RedisConnectionFactory.class);
        }

        @Bean
        StringRedisTemplate stringRedisTemplate() {
            return Mockito.mock(StringRedisTemplate.class);
        }
    }

    @BeforeEach
    void readDocument() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api-docs")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        document = new ObjectMapper().readTree(response.body());
    }

    @Test
    @DisplayName("제목과 로그인 방식과 사용할 수 있는 사람이 문서에 들어간다")
    void documentUsesProjectSettings() {
        // given
        List<String> withoutAccess = new ArrayList<>();

        // when
        eachOperation((name, operation) -> {
            if (!operation.path("description").asText().contains("사용할 수 있는 사람")) {
                withoutAccess.add(name);
            }
        });

        // then
        assertThat(document.at("/info/title").asText()).isEqualTo("Health MR API");
        assertThat(document.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
        assertThat(withoutAccess).isEmpty();
        assertThat(operation("/api/auth/login", "post").path("security")).isEmpty();
    }

    @Test
    @DisplayName("서버가 넣는 로그인 사용자는 입력값으로 보이지 않는다")
    void signedInUserIsNotAnInput() {
        // given
        List<String> exposed = new ArrayList<>();

        // when
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            List<String> injected = Arrays.stream(handler.getMethod().getParameters())
                    .filter(parameter -> parameter.isAnnotationPresent(AuthUser.class)).map(Parameter::getName).toList();
            for (String path : mapping.getPatternValues()) {
                for (var method : mapping.getMethodsCondition().getMethods()) {
                    for (JsonNode input : operation(path, method.name().toLowerCase()).path("parameters")) {
                        if ("query".equals(input.path("in").asText()) && injected.contains(input.path("name").asText())) {
                            exposed.add(method + " " + path);
                        }
                    }
                }
            }
        });

        // then
        assertThat(exposed).isEmpty();
    }

    @Test
    @DisplayName("모든 입력값과 모델 항목에 한국어 설명이 있고 페이지 조건은 낱개 값으로 보인다")
    void everyFieldIsDescribed() {
        // given
        List<String> missing = new ArrayList<>();
        List<String> pageObjects = new ArrayList<>();

        // when
        eachOperation((name, operation) -> operation.path("parameters").forEach(input -> {
            if (!input.path("description").asText().matches(KOREAN)) {
                missing.add(name + " " + input.path("name").asText());
            }
            if ("pageable".equals(input.path("name").asText())) {
                pageObjects.add(name);
            }
        }));
        document.at("/components/schemas").properties().forEach(schema -> schema.getValue().path("properties").properties()
                .forEach(field -> {
                    if (!field.getValue().path("description").asText().matches(KOREAN)) {
                        missing.add(schema.getKey() + "." + field.getKey());
                    }
                }));

        // then
        assertThat(missing).isEmpty();
        assertThat(pageObjects).isEmpty();
    }

    @Test
    @DisplayName("이름이 같은 두 요청 모델은 문서에서 서로 다른 모델로 나뉜다")
    void sameNamedModelsAreSeparated() {
        // given
        Map<String, Class<?>> owners = new HashMap<>();
        List<String> shared = new ArrayList<>();

        // when
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            for (Parameter parameter : handler.getMethod().getParameters()) {
                if (!parameter.isAnnotationPresent(RequestBody.class) || mapping.getMethodsCondition().getMethods().isEmpty()) {
                    continue;
                }
                String method = mapping.getMethodsCondition().getMethods().iterator().next().name().toLowerCase();
                String model = operation(mapping.getPatternValues().iterator().next(), method)
                        .at("/requestBody/content/application~1json/schema/$ref").asText();
                Class<?> before = model.isEmpty() ? null : owners.putIfAbsent(model, parameter.getType());
                if (before != null && before != parameter.getType()) {
                    shared.add(model);
                }
            }
        });

        // then
        assertThat(owners).isNotEmpty();
        assertThat(shared).isEmpty();
    }

    @Test
    @DisplayName("등록은 201 이고 돌려줄 내용이 없는 처리는 204 로 보인다")
    void successStatusMatchesController() {
        // given
        JsonNode grant = operation("/api/finance-permissions", "post").path("responses");
        JsonNode revoke = operation("/api/finance-permissions/{grantId}/revoke", "post").path("responses");

        // when then
        assertThat(grant.has("201")).isTrue();
        assertThat(grant.has("200")).isFalse();
        assertThat(revoke.has("204")).isTrue();
        assertThat(revoke.has("200")).isFalse();
        assertThat(revoke.has("409")).isTrue();
        assertThat(operation("/api/payment", "get").path("responses").at("/200/content").isEmpty()).isFalse();
    }

    @Test
    @DisplayName("수납 입력은 원무도 업무 권한이 있어야 한다고 적는다")
    void staffAlsoNeedsPermission() {
        // given
        String path = "/api/payment/{paymentId}";

        // when
        String description = operation(path, "put").path("description").asText();

        // then
        assertThat(description).contains("원무도").contains("CASH_COLLECT 권한");
        assertThat(document.at("/components/schemas/LogoutRequest/properties/token/description").asText()).contains("액세스 토큰");
    }

    private JsonNode operation(String path, String method) {
        return document.path("paths").path(path).path(method);
    }

    private void eachOperation(java.util.function.BiConsumer<String, JsonNode> work) {
        document.path("paths").properties().forEach(path -> path.getValue().properties()
                .forEach(operation -> work.accept(operation.getKey() + " " + path.getKey(), operation.getValue())));
    }
}
