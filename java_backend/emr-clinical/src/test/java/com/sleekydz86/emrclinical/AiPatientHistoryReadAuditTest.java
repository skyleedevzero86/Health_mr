package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.emrclinical.ai.controller.AIAgentController;
import com.sleekydz86.emrclinical.ai.dto.PatientHistoryAnalysisResponse;
import com.sleekydz86.emrclinical.ai.service.AIAnalysisService;
import com.sleekydz86.emrclinical.ai.service.AIRecommendationService;
import com.sleekydz86.emrclinical.ai.service.AIReportService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class AiPatientHistoryReadAuditTest {

    private AuditService auditService;
    private AIAnalysisService analysisService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        analysisService = spy(new AIAnalysisService(null, null, null, auditService));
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
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new AIAgentController(analysisService, mock(AIRecommendationService.class), mock(AIReportService.class)))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("환자 이력 분석을 읽으면 기록이 한 줄 남는다")
    void patientHistoryWritesOneRecord() throws Exception {
        // given
        doReturn(new PatientHistoryAnalysisResponse()).when(analysisService).analyzePatientHistory(9L, 100L);

        // when
        MvcResult result = mockMvc.perform(get("/api/ai/analysis/patient/100").param("reason", "재방문 확인")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "PatientHistoryAnalysis", "patient:100", "재방문 확인");
    }

    @Test
    @DisplayName("없는 환자는 404이고 기록이 남지 않는다")
    void missingPatientWritesNoRecord() throws Exception {
        // given
        doThrow(new NotFoundException("환자를 찾을 수 없습니다.")).when(analysisService).analyzePatientHistory(9L, 100L);

        // when
        MvcResult result = mockMvc.perform(get("/api/ai/analysis/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("NOT_FOUND 환자를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 응답에 환자 이름이 없다")
    void failsClosed() throws Exception {
        // given
        PatientHistoryAnalysisResponse response = PatientHistoryAnalysisResponse.builder().patientNo(100L).patientName("홍길동").build();
        doReturn(response).when(analysisService).analyzePatientHistory(9L, 100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/ai/analysis/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("홍길동");
    }

    @Test
    @DisplayName("사유가 너무 길면 400이다")
    void longReasonIs400() throws Exception {
        // given
        doReturn(new PatientHistoryAnalysisResponse()).when(analysisService).analyzePatientHistory(9L, 100L);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/ai/analysis/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }
}
