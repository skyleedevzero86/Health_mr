package com.sleekydz86.app;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, ManagementPortApplicationTest.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1"})
@ActiveProfiles("test")
class ManagementPortApplicationTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int serverPort;

    @Value("${local.management.port}")
    private int managementPort;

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

    @Test
    @DisplayName("관리용 포트에서는 인증 없이 지표와 상태만 열리고 상태 세부 정보와 다른 주소는 열리지 않는다")
    void managementPortServesOnlyMetricsAndHealth() throws Exception {
        // given
        String base = "http://127.0.0.1:" + managementPort;

        // when
        HttpResponse<String> prometheus = get(base + "/actuator/prometheus");
        HttpResponse<String> health = get(base + "/actuator/health");
        HttpResponse<String> env = get(base + "/actuator/env");

        // then
        assertThat(managementPort).isNotEqualTo(serverPort);
        assertThat(prometheus.statusCode()).isEqualTo(200);
        assertThat(prometheus.body()).contains("emr_ai_circuit_state", "emr_ai_budget_used_ratio",
                "application=\"emr-app\"");
        assertThat(health.statusCode()).isIn(200, 503);
        assertThat(health.body()).contains("\"status\"").doesNotContain("details", "components");
        assertThat(env.statusCode()).as("인증 없이 여는 주소는 두 개뿐이라 나머지는 인증을 요구함").isEqualTo(401);
    }

    @Test
    @DisplayName("업무 포트에서는 지표 주소와 AI 관리자 API가 토큰 없이 열리지 않는다")
    void applicationPortKeepsAuthentication() throws Exception {
        // given
        String base = "http://127.0.0.1:" + serverPort;

        // when
        HttpResponse<String> prometheus = get(base + "/actuator/prometheus");
        HttpResponse<String> adminStatus = get(base + "/api/admin/ai/status");

        // then
        assertThat(prometheus.statusCode()).isEqualTo(401);
        assertThat(adminStatus.statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> get(String url) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
