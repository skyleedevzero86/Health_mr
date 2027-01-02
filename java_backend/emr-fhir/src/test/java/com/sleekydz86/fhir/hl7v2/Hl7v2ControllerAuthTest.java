package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class Hl7v2ControllerAuthTest {

    private final Hl7v2Controller controller = new Hl7v2Controller(mock(Hl7v2AdtService.class), mock(Hl7v2InboundService.class), mock(org.springframework.beans.factory.ObjectProvider.class));
    private final AuthInterceptor interceptor = new AuthInterceptor();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "{0} {1} 허용={2}")
    @CsvSource({
            "adt,DOCTOR,true", "adt,NURSE,true", "adt,MEDICAL_RECORDS,true", "adt,ADMIN,true",
            "adt,STAFF,false", "adt,PHARMACIST,false", "adt,GUEST,false",
            "validate,MEDICAL_RECORDS,true", "validate,ADMIN,true",
            "receive,MEDICAL_RECORDS,true", "receive,ADMIN,true", "receive,DOCTOR,false", "receive,NURSE,false",
            "receive,STAFF,false", "receive,GUEST,false",
            "validate,DOCTOR,false", "validate,NURSE,false", "validate,STAFF,false", "validate,GUEST,false"
    })
    void rolesFollowPermissionTable(String method, String role, boolean allowed) throws Exception {
        // given
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        Method target = Arrays.stream(Hl7v2Controller.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        boolean result = interceptor.preHandle(new MockHttpServletRequest("GET", "/api/interop/hl7v2"), response,
                new HandlerMethod(controller, target));

        // then
        assertThat(result).isEqualTo(allowed);
        if (!allowed) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
    }
}
