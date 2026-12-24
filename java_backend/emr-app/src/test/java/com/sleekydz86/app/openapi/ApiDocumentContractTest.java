package com.sleekydz86.app.openapi;

import com.sleekydz86.core.common.annotation.AuthRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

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
