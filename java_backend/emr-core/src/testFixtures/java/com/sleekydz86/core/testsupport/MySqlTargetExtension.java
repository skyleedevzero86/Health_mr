package com.sleekydz86.core.testsupport;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

class MySqlTargetExtension implements ExecutionCondition, BeforeAllCallback, AfterAllCallback {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        return MySqlTarget.available()
                ? ConditionEvaluationResult.enabled("MySQL 시험 대상을 쓸 수 있다.")
                : ConditionEvaluationResult.disabled("직접 접속 설정이 없고 컨테이너도 허용되지 않는다.");
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        for (TestTarget target : targets(context.getRequiredTestClass())) {
            target.start();
        }
    }

    @Override
    public void afterAll(ExtensionContext context) throws Exception {
        for (TestTarget target : targets(context.getRequiredTestClass())) {
            target.stop();
        }
    }

    private static List<TestTarget> targets(Class<?> type) throws IllegalAccessException {
        List<TestTarget> found = new ArrayList<>();
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && TestTarget.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                found.add((TestTarget) field.get(null));
            }
        }
        return found;
    }
}
