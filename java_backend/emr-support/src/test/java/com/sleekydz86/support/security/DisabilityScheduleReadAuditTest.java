package com.sleekydz86.support.security;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.support.disability.controller.DisabilityController;
import com.sleekydz86.support.disability.dto.DisabilityResponse;
import com.sleekydz86.support.disability.dto.DisabilityWithCareInstitutionResponse;
import com.sleekydz86.support.disability.service.DisabilityService;
import com.sleekydz86.support.doctortreatment.controller.DoctorTreatmentController;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentResponse;
import com.sleekydz86.support.doctortreatment.service.DoctorTreatmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class DisabilityScheduleReadAuditTest {

    private static final String PERIOD = "/api/schedule/doctor/3/period?start=2026-12-01 09:00&end=2026-12-02 18:00";

    private AuditService auditService;
    private DisabilityService disabilityService;
    private DoctorTreatmentService scheduleService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        disabilityService = spy(new DisabilityService(null, null, null, null, auditService, null));
        scheduleService = spy(new DoctorTreatmentService(null, null, null, null, null, auditService));
        doReturn(mock(DisabilityResponse.class)).when(disabilityService).readDisabilityByPatientNo(100L);
        doReturn(List.of()).when(disabilityService).readAllDisabilities();
        doReturn(mock(DisabilityWithCareInstitutionResponse.class)).when(disabilityService).getDisabilityWithRecommendations(100L);
        doReturn(mock(DoctorTreatmentResponse.class)).when(scheduleService).getDoctorTreatment(5L);
        doReturn(List.of()).when(scheduleService).getDoctorTreatmentsByDoctor(3L);
        doReturn(List.of()).when(scheduleService).getDoctorTreatmentsByPatient(100L);
        doReturn(List.of()).when(scheduleService).getDoctorTreatmentsByPeriod(any(), any(), any());
        mockMvc = MockMvcBuilders.standaloneSetup(new DisabilityController(disabilityService), new DoctorTreatmentController(scheduleService))
                .setCustomArgumentResolvers(new LoginUser())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @ParameterizedTest
    @CsvSource({
            "/api/disability/read/100, Disability, patient:100",
            "/api/disability/read/all, Disability, all",
            "/api/disability/100/recommendations, Disability, recommendations:patient:100",
            "/api/schedule/5, DoctorTreatment, 5",
            "/api/schedule/doctor/3, DoctorTreatment, doctor:3",
            "/api/schedule/patient/100, DoctorTreatment, patient:100",
            PERIOD + ", DoctorTreatment, doctor:3:2026-12-01T09:00~2026-12-02T18:00"
    })
    @DisplayName("장애 정보와 의사 일정을 읽으면 로그인한 사람과 대상과 사유가 한 줄 남는다")
    void writesOneRecord(String path, String type, String target) throws Exception {
        // given
        // when
        MockHttpServletResponse response = mockMvc.perform(get(path).param("reason", "외래 진료")).andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(auditService).logRead(9L, type, target, "외래 진료");
        verifyNoMoreInteractions(auditService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/disability/read/100", "/api/disability/read/all", "/api/disability/100/recommendations",
            "/api/schedule/5", "/api/schedule/doctor/3", "/api/schedule/patient/100", PERIOD})
    @DisplayName("기록을 남기지 못하면 응답에 자료가 없다")
    void failsClosed(String path) throws Exception {
        // given
        doThrow(new IllegalStateException("기록 저장 실패")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MockHttpServletResponse response = mockMvc.perform(get(path)).andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isGreaterThanOrEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("\"data\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/disability/read/100", "/api/disability/100/recommendations", "/api/schedule/5"})
    @DisplayName("자료가 없으면 404 이고 기록도 남지 않는다")
    void missingWritesNoRecord(String path) throws Exception {
        // given
        NotFoundException missing = new NotFoundException("찾을 수 없습니다.");
        doThrow(missing).when(disabilityService).readDisabilityByPatientNo(100L);
        doThrow(missing).when(disabilityService).getDisabilityWithRecommendations(100L);
        doThrow(missing).when(scheduleService).getDoctorTreatment(5L);

        // when
        MockHttpServletResponse response = mockMvc.perform(get(path)).andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                .isEqualTo("NOT_FOUND 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    private static final class LoginUser implements HandlerMethodArgumentResolver {

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(AuthUser.class);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                      NativeWebRequest request, WebDataBinderFactory binderFactory) {
            return 9L;
        }
    }
}
