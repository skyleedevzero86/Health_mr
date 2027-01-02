package com.sleekydz86.care.consent.controller;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.care.consent.service.ConsentService;
import com.sleekydz86.care.consent.service.ConsentTemplateService;
import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

class ConsentControllerAuthTest {

    private final ConsentController consentController = new ConsentController(mock(ConsentService.class), mock(DocumentPrintLog.class));
    private final ConsentTemplateController templateController =
            new ConsentTemplateController(mock(ConsentTemplateService.class));
    private final AuthInterceptor authInterceptor = new AuthInterceptor();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "{0} {1} 허용={2}")
    @CsvSource({
            "issue,DOCTOR,true", "issue,ADMIN,true", "issue,NURSE,false", "issue,MEDICAL_RECORDS,false", "issue,STAFF,false",
            "explain,DOCTOR,true", "explain,NURSE,false", "explain,GUEST,false",
            "sign,NURSE,true", "sign,DOCTOR,true", "sign,MEDICAL_RECORDS,false", "sign,STAFF,false", "sign,GUEST,false",
            "confirm,DOCTOR,true", "confirm,ADMIN,true", "confirm,NURSE,false", "confirm,MEDICAL_RECORDS,false",
            "correct,DOCTOR,true", "correct,NURSE,false", "correct,STAFF,false",
            "cancelCorrection,DOCTOR,true", "cancelCorrection,ADMIN,true", "cancelCorrection,NURSE,false",
            "cancelCorrection,MEDICAL_RECORDS,false", "cancelCorrection,STAFF,false", "cancelCorrection,GUEST,false",
            "get,DOCTOR,true", "get,NURSE,true", "get,MEDICAL_RECORDS,true", "get,STAFF,false", "get,PHARMACIST,false", "get,GUEST,false",
            "history,MEDICAL_RECORDS,true", "history,STAFF,false",
            "listByPatient,NURSE,true", "listByPatient,PHARMACIST,false",
            "pdf,MEDICAL_RECORDS,true", "pdf,DOCTOR,true", "pdf,STAFF,false", "pdf,GUEST,false"
    })
    @DisplayName("동의서 API는 역할별 허용 여부가 권한 표와 같다")
    void consentRolesFollowPermissionTable(String method, String role, boolean allowed) throws Exception {
        // given when then
        assertThat(check(consentController, method, role)).isEqualTo(allowed);
    }

    @ParameterizedTest(name = "{0} {1} 허용={2}")
    @CsvSource({
            "create,ADMIN,true", "create,DOCTOR,false", "create,NURSE,false", "create,MEDICAL_RECORDS,false",
            "update,ADMIN,true", "update,DOCTOR,false",
            "publish,ADMIN,true", "publish,DOCTOR,false",
            "retire,ADMIN,true", "retire,NURSE,false",
            "revise,ADMIN,true", "revise,DOCTOR,false",
            "importDefaults,ADMIN,true", "importDefaults,DOCTOR,false",
            "list,DOCTOR,true", "list,NURSE,true", "list,MEDICAL_RECORDS,true", "list,STAFF,false", "list,GUEST,false",
            "get,DOCTOR,true", "get,GUEST,false"
    })
    @DisplayName("양식 관리 API는 관리자만 바꿀 수 있고 의료진은 읽기만 한다")
    void templateRolesFollowPermissionTable(String method, String role, boolean allowed) throws Exception {
        // given when then
        assertThat(check(templateController, method, role)).isEqualTo(allowed);
    }

    @Test
    @DisplayName("로그인하지 않으면 모든 동의서 API가 막힌다")
    void anonymousIsRejected() throws Exception {
        // given
        SecurityContextHolder.clearContext();
        Method target = Arrays.stream(ConsentController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("get")).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        boolean result = authInterceptor.preHandle(new MockHttpServletRequest("GET", "/api/consents/1"),
                response, new HandlerMethod(consentController, target));

        // then
        assertThat(result).isFalse();
    }

    private boolean check(Object controller, String method, String role) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        Method target = Arrays.stream(controller.getClass().getDeclaredMethods())
                .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean result = authInterceptor.preHandle(new MockHttpServletRequest("POST", "/api/consents"), response,
                new HandlerMethod(controller, target));
        if (!result) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
        return result;
    }
}
