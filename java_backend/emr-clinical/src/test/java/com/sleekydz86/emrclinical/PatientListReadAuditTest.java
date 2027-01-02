package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.domain.patient.controller.PatientController;
import com.sleekydz86.domain.patient.dto.PatientSearchRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class PatientListReadAuditTest {

    private static final Pageable PAGE = PageRequest.of(0, 20);
    private static final String SEARCH_NAME = "홍길동";

    private AuditService auditService;
    private PatientService service;
    private PatientEntity patient;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        service = spy(new PatientService(null, null, null, null, auditService, null));
        patient = mock(PatientEntity.class);
    }

    @Test
    @DisplayName("이름으로 검색하면 기록이 한 줄 남고 검색어는 남지 않는다")
    void nameSearchWritesOneRecordWithoutTheName() {
        // given
        doReturn(List.of(patient)).when(service).searchPatientsByName(SEARCH_NAME);

        // when
        service.readPatientsByName(9L, SEARCH_NAME, null);

        // then
        ArgumentCaptor<String> typeCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> targetCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditService, times(1)).logRead(eq(9L), typeCaptor.capture(), targetCaptor.capture(), eq(null));
        assertThat(typeCaptor.getValue()).isEqualTo("Patient");
        assertThat(targetCaptor.getValue()).isEqualTo("search:name");
        assertThat(typeCaptor.getValue() + targetCaptor.getValue()).doesNotContain(SEARCH_NAME);
    }

    @Test
    @DisplayName("상세 검색도 기록이 한 줄 남고 검색 조건 값은 남지 않는다")
    void advancedSearchWritesOneRecord() {
        // given
        PatientSearchRequest request = mock(PatientSearchRequest.class);
        doReturn(List.of(patient)).when(service).searchPatients(request);

        // when
        service.readPatientsByCriteria(9L, request, null);

        // then
        verify(auditService, times(1)).logRead(9L, "Patient", "search:advanced", null);
    }

    @Test
    @DisplayName("환자 목록과 최근 환자 조회는 기록이 한 줄씩 남는다")
    void listAndRecentWriteRecords() {
        // given
        Page<PatientEntity> page = new PageImpl<>(List.of(patient));
        doReturn(page).when(service).getAllPatients(PAGE);
        doReturn(List.of(patient)).when(service).getRecentPatients(7);

        // when
        service.readAllPatients(9L, PAGE, null);
        service.readRecentPatients(9L, 7, "복귀 확인");

        // then
        verify(auditService).logRead(9L, "Patient", "all", null);
        verify(auditService).logRead(9L, "Patient", "recent:7", "복귀 확인");
    }

    @Test
    @DisplayName("기록을 못 남기면 검색 결과를 돌려주지 않는다")
    void auditFailureBlocksSearch() {
        // given
        doReturn(List.of(patient)).when(service).searchPatientsByName(SEARCH_NAME);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = catchThrowable(() -> service.readPatientsByName(9L, SEARCH_NAME, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("사유가 너무 길면 환자 목록 응답이 400이다")
    void longReasonOnListIs400() throws Exception {
        // given
        PatientService mockedService = mock(PatientService.class);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다."))
                .when(mockedService).readAllPatients(any(), any(), any());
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
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new PatientController(mockedService))
                .setCustomArgumentResolvers(authUser, new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        // when
        MvcResult result = mockMvc.perform(get("/api/patient").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }
}
