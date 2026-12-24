package com.sleekydz86.app;

import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.domain.auth.service.AuthService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(classes = {EmrApplication.class, RateLimitHttpTest.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1",
                "rate-limit.per-user=5", "rate-limit.login-per-address=3", "rate-limit.refresh-per-address=4"})
@ActiveProfiles("test")
@DisplayName("실제 앱 경로의 요청 제한")
class RateLimitHttpTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @MockitoBean
    private AuthService authService;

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

    private HttpResponse<String> send(String method, String path, String body, String token, String forwardedFor) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Content-Type", "application/json").header("X-Forwarded-For", forwardedFor)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("로그인은 주소 머리글과 경로 표기를 바꿔도 상한 뒤에는 서비스에 닿지 않고 갱신과 업무는 따로 센다")
    void loginIsLimitedByRealAddress() throws Exception {
        // given
        admin(901L);
        String login = "{\"loginId\":\"user\",\"password\":\"wrong-password-1!\"}";
        List<Integer> first = IntStream.range(0, 3).mapToObj(i -> status("/api/auth/login", login, i)).toList();

        // when
        HttpResponse<String> limited = send("POST", "/api/auth/login", login, null, "198.51.100.77");
        int encoded = status("/api/auth/%6Cogin", login, 78);
        int refresh = status("/api/auth/refresh", "{\"refreshToken\":\"value\"}", 79);
        int work = send("GET", "/api/institutions", null, jwtUtil.generateAccessToken(901L, "ADMIN", null).getValue(), "198.51.100.80").statusCode();

        // then
        assertThat(first).doesNotContain(429);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("LOGIN_RATE_LIMIT_EXCEEDED");
        assertThat(Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 60);
        assertThat(encoded).isNotEqualTo(200);
        assertThat(refresh).isNotEqualTo(429);
        assertThat(work).isEqualTo(200);
        verify(authService, times(3)).login(any());
    }

    private void admin(long id) {
        new JdbcTemplate(dataSource).update("INSERT INTO `user` (id, role, account_status, login_id, password, name, created_date, last_modified_date) "
                + "VALUES (?, 'ADMIN', 'ACTIVE', ?, 'synthetic-not-a-password', '합성 관리자', NOW(), NOW())", id, "rate-" + id);
    }

    private int status(String path, String body, int number) {
        try {
            return send("POST", path, body, null, "198.51.100." + number).statusCode();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Test
    @DisplayName("로그인한 뒤에는 같은 주소여도 직원마다 따로 센다")
    void usersOnOneAddressAreCountedSeparately() throws Exception {
        // given
        admin(911L);
        admin(912L);
        String flooding = jwtUtil.generateAccessToken(911L, "ADMIN", null).getValue();
        String colleague = jwtUtil.generateAccessToken(912L, "ADMIN", null).getValue();
        for (int i = 0; i < 5; i++) {
            assertThat(send("GET", "/api/institutions", null, flooding, "198.51.100.1").statusCode()).isNotEqualTo(429);
        }

        // when
        HttpResponse<String> limited = send("GET", "/api/institutions", null, flooding, "198.51.100.2");
        int other = send("GET", "/api/institutions", null, colleague, "198.51.100.1").statusCode();

        // then
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("\"RATE_LIMIT_EXCEEDED\"");
        assertThat(limited.headers().firstValue("Retry-After")).isPresent();
        assertThat(other).isNotEqualTo(429);
    }
}
