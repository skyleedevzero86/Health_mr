package com.sleekydz86.core.testsupport;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(EnabledOnClickHouseTarget.Condition.class)
public @interface EnabledOnClickHouseTarget {

    class Condition implements ExecutionCondition {

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            return ClickHouseTarget.available()
                    ? ConditionEvaluationResult.enabled("ClickHouse 시험 대상을 쓸 수 있다.")
                    : ConditionEvaluationResult.disabled("ClickHouse 직접 접속 설정이 없고 컨테이너도 허용되지 않는다.");
        }
    }
}
