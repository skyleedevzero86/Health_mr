package com.sleekydz86.app.openapi;

import com.sleekydz86.core.common.annotation.AuthRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.models.OpenAPI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ApiDocumentContractTest {

    private static final String KOREAN = "(?s).*[가-힣].*";

    @Test
    @DisplayName("모든 컨트롤러와 주소에 한국어 Swagger 설명이 있다")
    void everyEndpointIsDescribed() throws Exception {
        // given
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<String> missing = new ArrayList<>();
        int endpoints = 0;

        // when
        for (var definition : scanner.findCandidateComponents("com.sleekydz86")) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            Tag tag = type.getAnnotation(Tag.class);
            if (tag == null || !tag.name().matches(KOREAN) && !tag.name().startsWith("HL7")) {
                missing.add(type.getSimpleName());
            }
            for (Method method : type.getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                    endpoints++;
                    Operation operation = method.getAnnotation(Operation.class);
                    if (operation == null || !operation.summary().matches(KOREAN)) {
                        missing.add(type.getSimpleName() + "." + method.getName());
                    }
                }
            }
        }

        // then
        assertThat(endpoints).isGreaterThan(400);
        assertThat(missing).as("Swagger 설명이 없는 곳").isEmpty();
    }

    @Test
    @DisplayName("API 문서는 따로 켜지 않으면 꺼져 있다")
    void documentIsOffByDefault() throws Exception {
        // given
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new ResourcePropertySource(new ClassPathResource("openapi-defaults.properties")));

        // when then
        assertThat(environment.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
    }

    @Test
    @DisplayName("켜지 않으면 문서 설정이 앱에 올라오지 않는다")
    void documentSettingsAreNotLoadedByDefault() {
        // given
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            context.register(OpenApiDefaults.class);

            // when
            context.refresh();

            // then
            assertThat(context.getBeanNamesForType(OpenApiDefaults.class)).hasSize(1);
            assertThat(context.getBeanNamesForType(OpenAPI.class)).isEmpty();
        }
    }

    @Test
    @DisplayName("등록과 빈 응답의 상태와 컨트롤러가 따로 보는 업무 권한이 설명에 적혀 있다")
    void statusAndPermissionAreWritten() throws Exception {
        // given
        List<Path> sources;
        try (Stream<Path> modules = Files.list(Path.of(".."))) {
            sources = modules.filter(module -> module.getFileName().toString().startsWith("emr-"))
                    .map(module -> module.resolve("src/main/java")).filter(Files::isDirectory).toList();
        }
        List<Path> controllers = new ArrayList<>();
        for (Path source : sources) {
            try (Stream<Path> files = Files.walk(source)) {
                files.filter(file -> file.toString().endsWith("Controller.java")).forEach(controllers::add);
            }
        }
        List<String> wrong = new ArrayList<>();
        int checked = 0;

        // when
        for (Path file : controllers) {
            String[] endpoints = Files.readString(file).split("@Operation\\(");
            for (int i = 1; i < endpoints.length; i++) {
                String endpoint = endpoints[i];
                boolean created = endpoint.contains("HttpStatus.CREATED") || endpoint.contains("ResponseEntity.created");
                boolean empty = endpoint.contains("noContent()") || endpoint.contains("HttpStatus.NO_CONTENT");
                if (created != endpoint.contains("responseCode = \"201\"") || empty != endpoint.contains("responseCode = \"204\"")) {
                    wrong.add(file.getFileName() + " " + i + "번째 상태");
                }
                Matcher required = Pattern.compile("financePermissionService\\.require\\(userId, FinancePermission\\.(\\w+)").matcher(endpoint);
                while (required.find()) {
                    checked++;
                    if (!endpoint.substring(0, endpoint.indexOf("public ")).contains(required.group(1) + " 권한이 있어야 한다")) {
                        wrong.add(file.getFileName() + " " + i + "번째 권한 " + required.group(1));
                    }
                }
            }
        }

        // then
        assertThat(controllers).hasSizeGreaterThan(70);
        assertThat(checked).isPositive();
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("사용할 수 있는 사람은 실제 권한 설정에서 읽는다")
    void accessComesFromAuthRole() throws Exception {
        // given
        AuthRole rule = Sample.class.getDeclaredMethod("collect").getAnnotation(AuthRole.class);

        // when
        String text = AccessAndErrorDescriber.accessOf(rule);

        // then
        assertThat(text).contains("원무", "시스템 관리자", "모두 있어야 함 PAYMENT_VIEW, CASH_COLLECT");
        assertThat(AccessAndErrorDescriber.accessOf(null)).startsWith("로그인한 직원");
    }

    private static final class Sample {

        @AuthRole(roles = {"STAFF"}, permissions = {"PAYMENT_VIEW", "CASH_COLLECT"})
        void collect() {
        }
    }
}
