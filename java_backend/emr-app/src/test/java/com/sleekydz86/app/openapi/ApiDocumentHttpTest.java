package com.sleekydz86.app.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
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
@ContextConfiguration(initializers = ApiDocumentHttpTest.LocalComputer.class)
@DisplayName("켠 상태에서 실제로 만들어진 API 문서")
class ApiDocumentHttpTest {

    private static final String KOREAN = "(?s).*[가-힣].*";
    private static final String WHO = "**사용할 수 있는 사람** ";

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

    static class LocalComputer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment().addActiveProfile("local");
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
    @DisplayName("내부 저장 모델과 저장된 비밀번호와 검색용 변환값은 문서에 없고 입원과 응급 조회는 진료 응답 모델을 쓴다")
    void storageModelsAreNotDocumented() {
        // given
        List<String> exposed = new ArrayList<>();

        // when
        document.at("/components/schemas").properties().forEach(schema -> {
            if (schema.getKey().endsWith("Entity")) {
                exposed.add(schema.getKey());
            }
            schema.getValue().path("properties").properties().forEach(property -> {
                if (property.getKey().endsWith("Entity") || property.getKey().endsWith("Hmac") || property.getKey().equals("passwordValue")) {
                    exposed.add(schema.getKey() + "." + property.getKey());
                }
            });
        });

        // then
        assertThat(exposed).isEmpty();
        for (String kind : List.of("inpatient", "emergency")) {
            for (String by : List.of("treatment/{treatmentId}", "checkin/{checkInId}")) {
                assertThat(operation("/api/treatment/" + kind + "/" + by, "get").at("/responses/200/content").toString())
                        .contains("#/components/schemas/TreatmentResponse\"");
                assertThat(operation("/api/treatment/" + kind + "/" + by, "get").path("description").asText())
                        .contains("treatmentId 는 진료 번호이자", "생성 시각과 수정 시각은", "진료의 값이다");
            }
        }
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

    @Test
    @DisplayName("로그인하지 않아도 되는 주소가 실제 서버의 판정과 같다")
    void openAddressesMatchServer() throws Exception {
        // given
        HttpClient client = HttpClient.newHttpClient();
        List<String> different = new ArrayList<>();
        List<String> open = new ArrayList<>();
        List<String> otherwise = new ArrayList<>();
        List<String> broken = new ArrayList<>();

        // when
        for (var path : document.path("paths").properties()) {
            for (var operation : path.getValue().properties()) {
                String name = operation.getKey() + " " + path.getKey();
                boolean documentedOpen = operation.getValue().path("description").asText().contains("로그인하지 않아도 쓸 수 있음");
                HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path.getKey().replaceAll("\\{[^}]+}", "1")))
                        .method(operation.getKey().toUpperCase(), HttpRequest.BodyPublishers.noBody()).build(),
                        HttpResponse.BodyHandlers.ofString());
                int status = answer.statusCode();
                boolean serverOpen = status != 401 && status != 403;
                if (!serverOpen && !(status == 401 && answer.body().contains("\"UNAUTHORIZED\""))) {
                    otherwise.add(name + " " + status);
                }
                if (serverOpen) {
                    open.add(name);
                }
                if (status >= 500) {
                    broken.add(name);
                }
                if (documentedOpen != serverOpen) {
                    different.add(name + " " + status);
                }
            }
        }

        // then
        assertThat(different).as("문서와 서버의 로그인 필요 여부가 다른 곳").isEmpty();
        assertThat(open).contains("post /api/auth/login");
        assertThat(otherwise).as("로그인하지 않아서가 아닌 다른 까닭으로 막힌 곳").isEmpty();
        assertThat(broken).as("본문 없는 요청이 서버 오류가 되는 곳").isEmpty();
    }

    @Test
    @DisplayName("문서에 적힌 직군이 실제 권한 검사를 통과하는 직군과 같다")
    void documentedRolesMatchInterceptor() throws Exception {
        // given
        Map<String, String> names = Map.of("ADMIN", "시스템 관리자", "DOCTOR", "의사", "NURSE", "간호사",
                "STAFF", "원무", "PHARMACIST", "약사", "MEDICAL_RECORDS", "의무기록", "WAIT", "승인 대기");
        AuthInterceptor interceptor = new AuthInterceptor();
        List<String> different = new ArrayList<>();
        int checked = 0;

        // when
        try {
            for (var entry : mappings.getHandlerMethods().entrySet()) {
                for (String path : entry.getKey().getPatternValues()) {
                    for (var method : entry.getKey().getMethodsCondition().getMethods()) {
                        String description = operation(path, method.name().toLowerCase()).path("description").asText();
                        if (!description.contains(WHO) || description.contains("로그인하지 않아도 쓸 수 있음")) {
                            continue;
                        }
                        String who = description.substring(description.lastIndexOf(WHO) + WHO.length()).split("\\.")[0];
                        for (var role : names.entrySet()) {
                            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("1", null,
                                    AuthorityUtils.createAuthorityList("ROLE_" + role.getKey())));
                            boolean allowed = interceptor.preHandle(new MockHttpServletRequest(method.name(), path),
                                    new MockHttpServletResponse(), entry.getValue());
                            boolean documented = who.equals("로그인한 직원") || List.of(who.split(", ")).contains(role.getValue());
                            checked++;
                            if (allowed != documented) {
                                different.add(method + " " + path + " " + role.getKey());
                            }
                        }
                    }
                }
            }
        } finally {
            SecurityContextHolder.clearContext();
        }

        // then
        assertThat(checked).isGreaterThan(400 * names.size());
        assertThat(different).as("문서와 서버의 직군이 다른 곳").isEmpty();
    }

    private JsonNode operation(String path, String method) {
        return document.path("paths").path(path).path(method);
    }

    private void eachOperation(java.util.function.BiConsumer<String, JsonNode> work) {
        document.path("paths").properties().forEach(path -> path.getValue().properties()
                .forEach(operation -> work.accept(operation.getKey() + " " + path.getKey(), operation.getValue())));
    }
}
