package com.sleekydz86.finance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DirectMySqlTestSupportGuardTest {

    @Test
    @DisplayName("허용된 통합 시험 데이터베이스 주소는 통과한다")
    void allowedIntegrationDatabasePasses() {
        // given
        String url = "jdbc:mysql://localhost:3306/health_mr_integration_test?useSSL=false";

        // when
        // then
        assertThatCode(() -> DirectMySqlTestSupport.requireAllowedTarget(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "허용 목록 밖 주소 {0} 는 중단된다")
    @ValueSource(strings = {
            "jdbc:mysql://localhost:3306/health_mr",
            "jdbc:mysql://localhost:3306/health_mr_test",
            "jdbc:mysql://localhost:3306/health_mr_integration_test2",
            "jdbc:mysql://localhost:3306/health_mr_integration",
            "jdbc:mysql://localhost:3306/idolglow",
            "jdbc:mysql://localhost:3307/health_mr_integration_test",
            "jdbc:mysql://example.test:3306/health_mr_integration_test"
    })
    void anythingOutsideAllowListIsRejected(String url) {
        // given
        // when
        // then
        assertThatThrownBy(() -> DirectMySqlTestSupport.requireAllowedTarget(url)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest(name = "보호 대상 {0} 에 연결되면 중단된다")
    @ValueSource(strings = {"health_mr", "health_mr_test"})
    void protectedDatabasesAreNeverAllowed(String database) {
        // given
        // when
        // then
        assertThatThrownBy(() -> DirectMySqlTestSupport.requireAllowedTarget("jdbc:mysql://localhost:3306/" + database))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(database);
    }
}
