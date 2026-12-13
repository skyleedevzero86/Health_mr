package com.sleekydz86.app;

import com.sleekydz86.core.common.annotation.AuthUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ControllerContractTest {

    @Test
    @DisplayName("AuthUser 파라미터는 모두 Long이다")
    void authUserParametersAreLong() throws Exception {
        // given
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<String> violations = new ArrayList<>();
        int scannedControllers = 0;

        // when
        for (BeanDefinition definition : scanner.findCandidateComponents("com.sleekydz86")) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            scannedControllers++;
            for (Method method : type.getDeclaredMethods()) {
                for (Parameter parameter : method.getParameters()) {
                    if (parameter.isAnnotationPresent(AuthUser.class) && parameter.getType() != Long.class) {
                        violations.add(type.getSimpleName() + "." + method.getName() + " -> " + parameter.getType().getSimpleName());
                    }
                }
            }
        }

        // then
        assertThat(scannedControllers).isGreaterThan(40);
        assertThat(violations).isEmpty();
    }
}
