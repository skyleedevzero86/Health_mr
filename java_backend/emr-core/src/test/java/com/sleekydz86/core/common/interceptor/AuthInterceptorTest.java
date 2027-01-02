package com.sleekydz86.core.common.interceptor;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.annotation.AuthRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuthInterceptorTest {

    private final AuthInterceptor interceptor = new AuthInterceptor();

    static class SampleController {
        @AuthRole({"PHARMACIST"})
        public void dispense() {
        }

        @AuthRole({"STAFF", "DOCTOR", "NURSE"})
        public void checkIn() {
        }
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private boolean call(String role, String methodName) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        HandlerMethod handler = new HandlerMethod(new SampleController(),
                SampleController.class.getMethod(methodName));
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("POST", "/x"), response, handler);
        if (!allowed) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
        return allowed;
    }

    @Test
    @DisplayName("ADMIN은 @AuthRole 목록에 없어도 통과한다")
    void adminPassesEveryRoleCheck() throws Exception {
        // given
        String role = "ADMIN";

        // when
        boolean dispense = call(role, "dispense");
        boolean checkIn = call(role, "checkIn");

        // then
        assertThat(dispense).isTrue();
        assertThat(checkIn).isTrue();
    }

    @Test
    @DisplayName("조제는 약사만, 의사는 거절된다")
    void dispenseIsPharmacistOnly() throws Exception {
        // given
        String allowedRole = "PHARMACIST";
        String deniedRole = "DOCTOR";

        // when
        boolean allowed = call(allowedRole, "dispense");
        boolean denied = call(deniedRole, "dispense");

        // then
        assertThat(allowed).isTrue();
        assertThat(denied).isFalse();
    }

    @Test
    @DisplayName("목록에 있는 NURSE는 통과하고, 없는 역할은 403")
    void nurseAllowedWhenListed() throws Exception {
        // given
        String listedRole = "NURSE";
        String unlistedRole = "MEDICAL_RECORDS";

        // when
        boolean listed = call(listedRole, "checkIn");
        boolean unlisted = call(unlistedRole, "checkIn");

        // then
        assertThat(listed).isTrue();
        assertThat(unlisted).isFalse();
    }
}
