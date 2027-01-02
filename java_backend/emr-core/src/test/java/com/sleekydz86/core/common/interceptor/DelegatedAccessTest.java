package com.sleekydz86.core.common.interceptor;

import com.sleekydz86.core.common.annotation.AuthRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DelegatedAccessTest {

    static class SampleController {
        @AuthRole(value = {"STAFF"}, permissions = {"PAYMENT_VIEW", "PAYMENT_CANCEL"})
        public void cancel() {
        }

        @AuthRole(value = {"STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
        public void surveys() {
        }

        @AuthRole({"STAFF"})
        public void statistics() {
        }
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static int call(DelegatedPermissionChecker checker, String name, String methodName) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                name, null, List.of(new SimpleGrantedAuthority("ROLE_NURSE"))));
        StaticListableBeanFactory beans = new StaticListableBeanFactory(
                checker == null ? Map.of() : Map.of("checker", checker));
        AuthInterceptor interceptor = new AuthInterceptor(beans.getBeanProvider(DelegatedPermissionChecker.class));
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(new MockHttpServletRequest("POST", "/x"), response,
                new HandlerMethod(new SampleController(), SampleController.class.getMethod(methodName)));
        assertThat(response.getErrorMessage()).isEqualTo(response.getStatus() == 200 ? null : "권한이 없습니다.");
        return response.getStatus();
    }

    private static DelegatedPermissionChecker holding(String... held) {
        return (userId, permissions) -> userId == 7L && Set.of(held).containsAll(List.of(permissions));
    }

    @Test
    @DisplayName("역할 밖 직원은 표시된 권한을 모두 가졌을 때만 통과한다")
    void passesOnlyWithEveryPermission() throws Exception {
        // given
        DelegatedPermissionChecker full = holding("PAYMENT_VIEW", "PAYMENT_CANCEL");
        DelegatedPermissionChecker part = holding("PAYMENT_VIEW");

        // when
        int allowed = call(full, "7", "cancel");
        int missing = call(part, "7", "cancel");
        int unmarked = call(full, "7", "statistics");

        // then
        assertThat(allowed).isEqualTo(200);
        assertThat(missing).isEqualTo(403);
        assertThat(unmarked).isEqualTo(403);
    }

    @Test
    @DisplayName("둘 가운데 하나면 되는 주소는 하나만 가져도 통과하고 하나도 없으면 막는다")
    void passesWithAnyListedPermission() throws Exception {
        // given
        DelegatedPermissionChecker viewer = holding("SURVEY_VIEW");
        DelegatedPermissionChecker manager = holding("SURVEY_MANAGE");
        DelegatedPermissionChecker other = holding("PAYMENT_VIEW");

        // when
        List<Integer> allowed = List.of(call(viewer, "7", "surveys"), call(manager, "7", "surveys"));
        List<Integer> refused = List.of(call(other, "7", "surveys"), call(null, "7", "surveys"),
                call(viewer, "anonymousUser", "surveys"));

        // then
        assertThat(allowed).containsOnly(200);
        assertThat(refused).containsOnly(403);
    }

    @Test
    @DisplayName("권한을 확인할 수 없거나 사용자 번호를 알 수 없으면 막는다")
    void deniesWhenUnknown() throws Exception {
        // given
        DelegatedPermissionChecker full = holding("PAYMENT_VIEW", "PAYMENT_CANCEL");

        // when
        int noChecker = call(null, "7", "cancel");
        int unknownUser = call(full, "anonymousUser", "cancel");

        // then
        assertThat(noChecker).isEqualTo(403);
        assertThat(unknownUser).isEqualTo(403);
    }
}
