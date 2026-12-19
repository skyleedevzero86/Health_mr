package com.sleekydz86.core.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.util.matcher.RequestMatcher;

import static org.assertj.core.api.Assertions.assertThat;

class ManagementEndpointMatcherTest {

    private static MockHttpServletRequest request(String method, String uri, int localPort) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setLocalPort(localPort);
        return request;
    }

    @Test
    @DisplayName("관리용 포트로 들어온 지표와 상태 조회만 인증 없이 허용한다")
    void allowsOnlyTwoPathsOnManagementPort() {
        // given
        MockEnvironment environment = new MockEnvironment()
                .withProperty("server.port", "8080")
                .withProperty("management.server.port", "9091");
        RequestMatcher matcher = SecurityConfig.managementEndpointMatcher(environment);

        // when
        // then
        assertThat(matcher.matches(request("GET", "/actuator/prometheus", 9091))).isTrue();
        assertThat(matcher.matches(request("GET", "/actuator/health", 9091))).isTrue();
        assertThat(matcher.matches(request("GET", "/actuator/env", 9091))).isFalse();
        assertThat(matcher.matches(request("POST", "/actuator/prometheus", 9091))).isFalse();
        assertThat(matcher.matches(request("GET", "/actuator/prometheus", 8080))).isFalse();
    }

    @Test
    @DisplayName("관리용 포트를 업무 포트와 같게 설정하면 인증 없이 열리지 않는다")
    void samePortAsApplicationIsNeverPermitted() {
        // given
        MockEnvironment environment = new MockEnvironment()
                .withProperty("server.port", "8080")
                .withProperty("management.server.port", "8080");
        RequestMatcher matcher = SecurityConfig.managementEndpointMatcher(environment);

        // when
        boolean prometheus = matcher.matches(request("GET", "/actuator/prometheus", 8080));
        boolean health = matcher.matches(request("GET", "/actuator/health", 8080));

        // then
        assertThat(prometheus).isFalse();
        assertThat(health).isFalse();
    }

    @Test
    @DisplayName("관리용 포트 설정이 없으면 아무것도 허용하지 않는다")
    void nothingPermittedWithoutManagementPort() {
        // given
        MockEnvironment environment = new MockEnvironment().withProperty("server.port", "8080");
        RequestMatcher matcher = SecurityConfig.managementEndpointMatcher(environment);

        // when
        boolean result = matcher.matches(request("GET", "/actuator/prometheus", 8080));

        // then
        assertThat(result).isFalse();
    }
}
