package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiOpsAdminAuthorizationTest {

    private final AuthInterceptor interceptor = new AuthInterceptor();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("AI 관리자 API는 모두 ADMIN 역할만 허용한다")
    void everyEndpointRequiresAdmin() {
        // given
        List<Method> endpoints = endpoints();

        // when
        List<String> missing = new ArrayList<>();
        for (Method method : endpoints) {
            AuthRole role = method.getAnnotation(AuthRole.class);
            if (role == null || !List.of(role.roles()).equals(List.of("ADMIN")) || role.value().length > 0) {
                missing.add(method.getName());
            }
        }

        // then
        assertThat(endpoints).hasSize(6);
        assertThat(missing).isEmpty();
    }

    @Test
    @DisplayName("의사 간호사 원무 역할은 거절되고 로그인하지 않으면 401이며 관리자만 통과한다")
    void nonAdminRolesAreRejected() throws Exception {
        // given
        List<Method> endpoints = endpoints();

        for (Method method : endpoints) {
            HandlerMethod handler = new HandlerMethod(new AiOpsAdminController(null), method);

            // when
            MockHttpServletResponse anonymous = new MockHttpServletResponse();
            boolean anonymousPassed = interceptor.preHandle(request(), anonymous, handler);

            // then
            assertThat(anonymousPassed).isFalse();
            assertThat(anonymous.getStatus()).isEqualTo(401);
            assertThat(RejectionReason.of(anonymous.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), anonymous.getErrorMessage()))
                    .isEqualTo("본문 없음 로그인이 필요합니다.");
            for (String role : List.of("DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS", "WAIT")) {
                authenticate(role);
                MockHttpServletResponse response = new MockHttpServletResponse();
                assertThat(interceptor.preHandle(request(), response, handler)).as(method.getName() + " " + role)
                        .isFalse();
                assertThat(response.getStatus()).isEqualTo(403);
                assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                        .isEqualTo("본문 없음 권한이 없습니다.");
            }
            authenticate("ADMIN");
            assertThat(interceptor.preHandle(request(), new MockHttpServletResponse(), handler)).isTrue();
            SecurityContextHolder.clearContext();
        }
    }

    private static List<Method> endpoints() {
        List<Method> endpoints = new ArrayList<>();
        for (Method method : AiOpsAdminController.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PostMapping.class)
                    || method.isAnnotationPresent(PutMapping.class)) {
                endpoints.add(method);
            }
        }
        return endpoints;
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/api/admin/ai/status");
    }

    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
