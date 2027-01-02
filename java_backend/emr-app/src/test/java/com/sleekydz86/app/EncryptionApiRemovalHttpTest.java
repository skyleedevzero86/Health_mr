package com.sleekydz86.app;

import com.sleekydz86.app.testsupport.RejectionReasons;
import com.sleekydz86.core.testsupport.RejectionReason;
import org.junit.jupiter.api.extension.ExtendWith;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TenantResolver;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import io.swagger.v3.oas.models.OpenAPI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, EncryptionApiRemovalHttpTest.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "SWAGGER_ENABLED=true",
                "springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
@ActiveProfiles("test")
@ExtendWith(RejectionReasons.class)
class EncryptionApiRemovalHttpTest {

    private static final String SYNTHETIC_PLAIN = "SYN-SEC1-PLAIN-0001";
    private static final List<String> REMOVED_PATHS = List.of("/api/encryption/decrypt", "/api/encryption/encrypt");

    private final HttpClient client = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int serverPort;

    @Value("${local.management.port}")
    private int managementPort;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private EncryptionService encryptionService;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @MockitoBean
    private TokenBlacklistService tokenBlacklistService;

    @MockitoBean
    private TenantResolver tenantResolver;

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
    @DisplayName("암호화 복호화 외부 경로는 처리기 등록 목록에 없다")
    void noHandlerIsRegisteredForEncryptionPaths() {
        // given
        List<String> patterns = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .toList();

        // when
        List<String> encryptionPatterns = patterns.stream()
                .filter(pattern -> pattern.startsWith("/api/encryption"))
                .toList();

        // then
        assertThat(patterns).isNotEmpty();
        assertThat(encryptionPatterns).isEmpty();
    }

    @Test
    @DisplayName("토큰 없이 부르면 두 경로 모두 인증 단계에서 막힌다")
    void removedPathsWithoutTokenAreRejected() throws Exception {
        // given
        String body = decryptBody(encryptionService.encrypt(SYNTHETIC_PLAIN));

        // when
        for (String path : REMOVED_PATHS) {
            HttpResponse<String> response = post(path, body, null);

            // then
            assertThat(response.statusCode()).as(path).isEqualTo(401);
            assertThat(RejectionReason.of(response.body(), null)).as(path).isEqualTo("UNAUTHORIZED 인증이 필요합니다.");
            assertThat(response.body()).as(path).doesNotContain(SYNTHETIC_PLAIN);
        }
    }

    @Test
    @DisplayName("관리자와 직원과 의사 토큰으로 불러도 성공 응답과 평문과 암호문이 없고 세 역할 모두 404 이다")
    void removedPathsWithValidTokensAreNotServed() throws Exception {
        // given
        Mockito.when(tenantResolver.isActiveInstitution("T001")).thenReturn(true);
        Mockito.when(tenantResolver.findInstitutionCodesByUserId(Mockito.anyLong())).thenReturn(List.of("T001"));
        String encrypted = encryptionService.encrypt(SYNTHETIC_PLAIN);
        String body = decryptBody(encrypted);
        List<String> bearers = List.of(
                jwtUtil.generateAccessToken(1L, "ADMIN", "T001").getValue(),
                jwtUtil.generateAccessToken(4L, "STAFF", "T001").getValue(),
                jwtUtil.generateAccessToken(2L, "DOCTOR", "T001").getValue());

        // when
        for (String bearer : bearers) {
            for (String path : REMOVED_PATHS) {
                HttpResponse<String> response = post(path, body, bearer);

                // then
                assertThat(response.statusCode()).as(path).isEqualTo(404);
                assertThat(RejectionReason.of(response.body(), null)).as(path).isEqualTo("NOT_FOUND 요청한 리소스를 찾을 수 없습니다.");
                assertThat(response.body()).as(path).doesNotContain(SYNTHETIC_PLAIN).doesNotContain(encrypted);
            }
        }
    }

    @Test
    @DisplayName("내부 암호화 서비스는 그대로 남아 암호화 뒤 복호화하면 원문이 된다")
    void internalEncryptionServiceStillWorks() {
        // given
        String plain = SYNTHETIC_PLAIN;

        // when
        String encrypted = encryptionService.encrypt(plain);
        String decrypted = encryptionService.decrypt(encrypted);

        // then
        assertThat(encrypted).isNotEqualTo(plain);
        assertThat(decrypted).isEqualTo(plain);
    }

    @Test
    @DisplayName("로컬이나 개발 환경이 아니면 켜기 값을 넣어도 API 문서와 문서 화면이 404 이다")
    void apiDocumentIsNotServedOutsideDevelopment() throws Exception {
        // given
        List<String> paths = List.of("/api-docs", "/api-docs.yaml", "/api-docs/swagger-config", "/swagger", "/swagger-ui.html",
                "/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs.yaml", "/webjars/swagger-ui/index.html");

        for (String path : paths) {
            // when
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).build(),
                    HttpResponse.BodyHandlers.ofString());

            // then
            assertThat(response.statusCode()).as(path).isEqualTo(404);
            assertThat(response.body()).as(path).doesNotContain("\"paths\"", "configUrl", "<html");
        }
        int managed = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort + "/api-docs")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
        assertThat(managed).isEqualTo(404);
        assertThat(context.getBeansOfType(OpenAPI.class)).isEmpty();
        assertThat(Arrays.stream(context.getBeanDefinitionNames()).map(context::getType).filter(Objects::nonNull)
                .map(Class::getName).filter(name -> name.startsWith("org.springdoc.webmvc.api") || name.startsWith("org.springdoc.webmvc.ui")))
                .isEmpty();
    }

    private String decryptBody(String encryptedText) {
        return "{\"encryptedText\":\"" + encryptedText + "\"}";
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
