package com.sleekydz86.care.signature.controller;

import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.dto.SignatureStopRequest;
import com.sleekydz86.care.signature.entity.SignatureMethod;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MySignatureControllerAuthTest {

    private final StaffSignatureService service = mock(StaffSignatureService.class);
    private final MySignatureController controller = new MySignatureController(service);

    @Test
    @DisplayName("모든 주소는 의사에게만 열리고 다른 직원 번호를 받는 자리가 없다")
    void onlyDoctorAndNoOtherOwner() {
        // given
        List<Method> endpoints = Arrays.stream(MySignatureController.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers())).toList();

        // when then
        assertThat(endpoints).hasSize(4).allSatisfy(method -> {
            assertThat(method.getAnnotation(AuthRole.class).value()).containsExactly("DOCTOR");
            assertThat(method.getParameters()[0].isAnnotationPresent(AuthUser.class)).isTrue();
            for (Parameter parameter : method.getParameters()) {
                assertThat(parameter.isAnnotationPresent(PathVariable.class)).isFalse();
                assertThat(parameter.isAnnotationPresent(RequestParam.class)).isFalse();
            }
        });
    }

    @Test
    @DisplayName("서명 그림 응답은 브라우저에 저장하지 않게 한다")
    void imageIsNotStored() {
        // given
        when(service.image(2L)).thenReturn(new byte[]{1});

        // when then
        assertThat(controller.image(2L).getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    }

    @Test
    @DisplayName("요청을 글자로 바꾸어도 서명 그림과 비밀번호가 나오지 않는다")
    void requestTextHidesSecrets() {
        // given when then
        assertThat(new SignatureRegisterRequest(SignatureMethod.DRAW, "aW1hZ2U=", "Secret!23").toString())
                .doesNotContain("aW1hZ2U", "Secret");
        assertThat(new SignatureStopRequest("Secret!23").toString()).doesNotContain("Secret");
    }
}
