package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class Hl7v2ControllerHttpTest {

    private final Hl7v2AdtService service = new Hl7v2AdtService(mock(com.sleekydz86.domain.patient.service.PatientService.class));
    private final Hl7v2AdtService mockService = mock(Hl7v2AdtService.class);
    private MockMvc mockMvc;
    private MockMvc realMvc;

    @BeforeEach
    void setUp() {
        HandlerMethodArgumentResolver authUser = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthUser.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return 9L;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(new Hl7v2Controller(mockService, mock(Hl7v2InboundService.class), mock(org.springframework.beans.factory.ObjectProvider.class)))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        realMvc = MockMvcBuilders.standaloneSetup(new Hl7v2Controller(service, mock(Hl7v2InboundService.class), mock(org.springframework.beans.factory.ObjectProvider.class)))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("조회 응답은 텍스트 UTF-8이고 사용자 번호가 서비스로 전달된다")
    void adtResponseHeadersAndUser() throws Exception {
        // given
        when(mockService.buildAdt(eq(9L), eq(1001L), eq("A04"), any())).thenReturn("MSH|^~\\&|한글\r");

        // when
        MvcResult result = mockMvc.perform(get("/api/interop/hl7v2/adt/1001").param("event", "A04")
                .param("reason", "전원")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).startsWith("text/plain").containsIgnoringCase("utf-8");
        assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("한글");
        verify(mockService).buildAdt(9L, 1001L, "A04", "전원");
    }

    @Test
    @DisplayName("검증 API는 한글 이름이 든 UTF-8 본문을 읽고 AA를 돌려준다")
    void validateReadsUtf8() throws Exception {
        // given
        String body = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||홍길동|||M\r";

        // when
        MvcResult result = realMvc.perform(post("/api/interop/hl7v2/validate")
                .contentType("text/plain;charset=UTF-8").content(body.getBytes(StandardCharsets.UTF_8))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("본문이 비어 있거나 다른 형식이어도 500이 아니라 AR 응답이다")
    void emptyOrWrongTypeGivesAck() throws Exception {
        // given when
        MvcResult empty = realMvc.perform(post("/api/interop/hl7v2/validate").contentType("text/plain")).andReturn();
        MvcResult json = realMvc.perform(post("/api/interop/hl7v2/validate").contentType("application/json")
                .content("{\"a\":1}")).andReturn();

        // then
        assertThat(empty.getResponse().getStatus()).isEqualTo(200);
        assertThat(empty.getResponse().getContentAsString()).contains("MSA|AR|");
        assertThat(json.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.getResponse().getContentAsString()).contains("MSA|AR|");
    }

    @Test
    @DisplayName("UTF-8이 아닌 바이트가 섞인 본문은 대체 문자로 바꾸지 않고 400으로 거부한다")
    void invalidUtf8Rejected() throws Exception {
        // given
        byte[] euckr = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||".getBytes(StandardCharsets.UTF_8);
        byte[] bad = java.util.Arrays.copyOf(euckr, euckr.length + 3);
        bad[euckr.length] = (byte) 0xC8;
        bad[euckr.length + 1] = (byte) 0xAB;
        bad[euckr.length + 2] = (byte) 0xB1;

        // when
        MvcResult result = realMvc.perform(post("/api/interop/hl7v2/validate").contentType("text/plain")
                .content(bad)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 메시지는 UTF-8이어야 합니다.");
    }

    @Test
    @DisplayName("본문이 3MB를 넘으면 읽지 않고 400으로 거부한다")
    void oversizedBodyRejected() throws Exception {
        // given
        byte[] huge = new byte[Hl7v2Controller.MAX_BODY_BYTES + 10];
        java.util.Arrays.fill(huge, (byte) 'A');

        // when
        MvcResult result = realMvc.perform(post("/api/interop/hl7v2/validate").contentType("text/plain")
                .content(huge)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 메시지는 3MB 이하여야 합니다.");
    }
}
