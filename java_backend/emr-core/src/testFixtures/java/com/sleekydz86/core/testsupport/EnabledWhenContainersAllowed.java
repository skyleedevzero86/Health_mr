package com.sleekydz86.core.testsupport;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(EnabledWhenContainersAllowed.Condition.class)
public @interface EnabledWhenContainersAllowed {

    class Condition implements ExecutionCondition {

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            return MySqlTarget.containerAllowed()
                    ? ConditionEvaluationResult.enabled("시험용 컨테이너가 허용된 환경이다.")
                    : ConditionEvaluationResult.disabled("시험용 컨테이너가 허용되지 않는 환경이다.");
        }
    }
}
