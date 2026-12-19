package com.sleekydz86.app;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiIsolationArchitectureTest {

    private static final String AI_PACKAGE = "com.sleekydz86.core.ai";
    private static final List<String> ALLOWED_USERS = List.of(AI_PACKAGE, "com.sleekydz86.finance.quality");

    @Test
    @DisplayName("접수 진료 처방 수납 코드는 AI 패키지를 쓰지 않아서 AI 장애가 업무 코드로 번지지 않는다")
    void businessCodeDoesNotDependOnAi() throws Exception {
        // given
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                return true;
            }
        };
        scanner.addIncludeFilter((reader, factory) -> true);
        List<String> violations = new ArrayList<>();
        int scanned = 0;

        // when
        for (BeanDefinition definition : scanner.findCandidateComponents("com.sleekydz86")) {
            String name = definition.getBeanClassName();
            if (name == null || ALLOWED_USERS.stream().anyMatch(name::startsWith)) {
                continue;
            }
            Class<?> type = Class.forName(name, false, getClass().getClassLoader());
            scanned++;
            for (Field field : type.getDeclaredFields()) {
                check(violations, name, field.getType());
            }
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                for (Class<?> parameter : constructor.getParameterTypes()) {
                    check(violations, name, parameter);
                }
            }
            for (Method method : type.getDeclaredMethods()) {
                check(violations, name, method.getReturnType());
                for (Class<?> parameter : method.getParameterTypes()) {
                    check(violations, name, parameter);
                }
            }
        }

        // then
        assertThat(scanned).isGreaterThan(300);
        assertThat(violations).isEmpty();
    }

    private static void check(List<String> violations, String owner, Class<?> type) {
        if (type.getName().startsWith(AI_PACKAGE)) {
            violations.add(owner + " -> " + type.getName());
        }
    }
}
