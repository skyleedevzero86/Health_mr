package com.sleekydz86.app;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.junit.jupiter.api.extension.ExtendWith;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.domain.auth.dto.TokenResponse;
import com.sleekydz86.domain.auth.service.AuthService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = {EmrApplication.class, AuthRefreshSecurityHttpTest.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1"})
@ActiveProfiles("test")
@ExtendWith(RejectionReasons.class)
class AuthRefreshSecurityHttpTest {

    private static final String BODY = "{\"refreshToken\":\"synthetic-refresh\"}";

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

    @Test
    @DisplayName("갱신 요청은 접근 토큰 없이도 서비스까지 도달하고 새 토큰을 돌려준다")
    void refreshWithoutBearerReachesService() throws Exception {
        // given
        when(authService.refreshToken("synthetic-refresh")).thenReturn(TokenResponse.of("new-access", "new-refresh"));

        // when
        HttpResponse<String> response = post("/api/auth/refresh", BODY, null);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("new-access").contains("new-refresh");
        verify(authService).refreshToken("synthetic-refresh");
    }

    @Test
    @DisplayName("만료된 접근 토큰을 붙인 갱신 요청은 필터에서 401 로 끝나고 서비스는 호출되지 않는다")
    void refreshWithExpiredBearerIsRejectedByFilter() throws Exception {
        // given
        Date past = new Date(System.currentTimeMillis() - 60_000L);
        String expired = Jwts.builder()
                .setSubject("7")
                .claim("role", "STAFF")
                .setIssuedAt(new Date(past.getTime() - 60_000L))
                .setExpiration(past)
                .signWith(jwtUtil.getSigningKey(), SignatureAlgorithm.HS512)
                .compact();

        // when
        HttpResponse<String> response = post("/api/auth/refresh", BODY, expired);

        // then
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(reason -> assertThat(reason).contains("invalid_token"));
        verify(authService, never()).refreshToken(anyString());
    }

    @Test
    @DisplayName("갱신 경로만 열렸고 보호된 일반 API 와 다른 인증 API 는 토큰 없이 열리지 않는다")
    void otherProtectedEndpointsStayClosed() throws Exception {
        // given
        String base = "http://127.0.0.1:" + serverPort;

        // when
        HttpResponse<String> patients = client.send(HttpRequest.newBuilder(URI.create(base + "/api/patient?page=0&size=1")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> logout = post("/api/auth/logout", "{\"token\":\"x\"}", null);
        HttpResponse<String> refreshGet = client.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/refresh")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(patients.statusCode()).isEqualTo(401);
        assertThat(logout.statusCode()).isEqualTo(401);
        assertThat(refreshGet.statusCode()).isEqualTo(401);
        verify(authService, never()).logout(anyString(), Mockito.any());
        admin(908L);
        assertThat(post("/api/auth/logout", "{\"token\":\"x\"}", jwtUtil.generateAccessToken(908L, "ADMIN", null).getValue()).statusCode())
                .as("로그인한 직원의 로그아웃").isEqualTo(200);
    }

    @Test
    @DisplayName("갱신 토큰을 접근 토큰처럼 붙여도 역할이 필요한 업무 API 는 열리지 않는다")
    void refreshTokenCannotBeUsedAsAccessToken() throws Exception {
        // given
        admin(907L);
        String refreshAsBearer = jwtUtil.generateRefreshToken(907L).getValue();
        assertThat(institutionsWith(jwtUtil.generateAccessToken(907L, "ADMIN", null).getValue())).as("접근 토큰으로는 정상 조회").isEqualTo(200);

        // when
        HttpResponse<String> patients = client.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + serverPort + "/api/patient?page=0&size=1"))
                .header("Authorization", "Bearer " + refreshAsBearer).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(patients.statusCode()).isEqualTo(401);
        assertThat(institutionsWith(refreshAsBearer)).as("같은 직원의 갱신 토큰").isEqualTo(401);
    }

    private void admin(long id) {
        new JdbcTemplate(dataSource).update("INSERT INTO `user` (id, role, account_status, login_id, password, name, created_date, last_modified_date) "
                + "VALUES (?, 'ADMIN', 'ACTIVE', ?, 'synthetic-not-a-password', '합성 관리자', NOW(), NOW())", id, "rate-" + id);
    }

    private int institutionsWith(String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/api/institutions"))
                .header("Authorization", "Bearer " + bearer).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private HttpResponse<String> post(String path, String body, String bearer) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
