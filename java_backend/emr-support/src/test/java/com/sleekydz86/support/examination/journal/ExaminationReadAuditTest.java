package com.sleekydz86.support.examination.journal;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.support.examination.journal.controller.BloodBankController;
import com.sleekydz86.support.examination.journal.controller.ExaminationResultController;
import com.sleekydz86.support.examination.journal.dto.BloodBankResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultResponse;
import com.sleekydz86.support.examination.journal.service.BloodBankService;
import com.sleekydz86.support.examination.journal.service.ExaminationResultService;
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

import java.time.LocalDate;
import java.util.List;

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

class ExaminationReadAuditTest {

    private AuditService auditService;
    private ExaminationResultService resultService;
    private BloodBankService bloodBankService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        resultService = spy(new ExaminationResultService(null, null, null, null, auditService, null));
        bloodBankService = spy(new BloodBankService(null, null, null, null, null, auditService));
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
                        new ExaminationResultController(resultService), new BloodBankController(bloodBankService))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("검사 결과 상세를 읽으면 기록이 한 줄 남는다")
    void resultDetailWritesOneRecord() throws Exception {
        // given
        doReturn(new ExaminationResultResponse()).when(resultService).getResult(1L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/1").param("reason", "외래 진료")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ExaminationResult", "1", "외래 진료");
    }

    @Test
    @DisplayName("환자별 검사 결과를 읽으면 기록이 한 줄 남는다")
    void resultByPatientWritesOneRecord() throws Exception {
        // given
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByPatient(100L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ExaminationResult", "patient:100", null);
    }

    @Test
    @DisplayName("없는 검사 결과는 404이고 기록이 남지 않는다")
    void missingResultWritesNoRecord() throws Exception {
        // given
        doThrow(new IllegalArgumentException("검사 결과를 찾을 수 없습니다.")).when(resultService).getResult(7L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/7")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("코드 없음 검사 결과를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 검사 결과 상세 응답에 데이터가 없다")
    void resultDetailFailsClosed() throws Exception {
        // given
        doReturn(new ExaminationResultResponse()).when(resultService).getResult(1L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/1")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isGreaterThanOrEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("기록을 못 남기면 환자별 검사 결과 응답에 데이터가 없다")
    void resultByPatientFailsClosed() throws Exception {
        // given
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByPatient(100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("사유가 너무 길면 환자별 검사 결과도 400이다")
    void resultByPatientLongReasonIs400() throws Exception {
        // given
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByPatient(100L);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }

    @Test
    @DisplayName("혈액은행 상세를 읽으면 기록이 한 줄 남는다")
    void bloodBankDetailWritesOneRecord() throws Exception {
        // given
        doReturn(new BloodBankResponse()).when(bloodBankService).getBloodBank(3L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/3")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "BloodBank", "3", null);
    }

    @Test
    @DisplayName("환자별 혈액은행을 읽으면 기록이 한 줄 남는다")
    void bloodBankByPatientWritesOneRecord() throws Exception {
        // given
        doReturn(List.of(new BloodBankResponse())).when(bloodBankService).getBloodBanksByPatient(100L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "BloodBank", "patient:100", null);
    }

    @Test
    @DisplayName("없는 혈액은행은 404이고 기록이 남지 않는다")
    void missingBloodBankWritesNoRecord() throws Exception {
        // given
        doThrow(new IllegalArgumentException("혈액은행 정보를 찾을 수 없습니다.")).when(bloodBankService).getBloodBank(8L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/8")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("코드 없음 혈액은행 정보를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 혈액은행 응답에 데이터가 없다")
    void bloodBankFailsClosed() throws Exception {
        // given
        doReturn(List.of(new BloodBankResponse())).when(bloodBankService).getBloodBanksByPatient(100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("검사별 검사 결과를 읽으면 기록이 한 줄 남는다")
    void resultByExaminationWritesOneRecord() throws Exception {
        // given
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByExamination(4L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/examination/4")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ExaminationResult", "examination:4", null);
    }

    @Test
    @DisplayName("날짜별 검사 결과를 읽으면 날짜가 기록 대상에 남는다")
    void resultByDateWritesOneRecord() {
        // given
        LocalDate date = LocalDate.of(2026, 12, 13);
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByDate(date);

        // when
        resultService.readResultsByDate(9L, date, null);

        // then
        verify(auditService, times(1)).logRead(9L, "ExaminationResult", "date:2026-12-13", null);
    }

    @Test
    @DisplayName("혈액형별 혈액은행을 읽으면 기록이 한 줄 남는다")
    void bloodBankByTypeWritesOneRecord() throws Exception {
        // given
        doReturn(List.of(new BloodBankResponse())).when(bloodBankService).getBloodBanksByBloodType("A");

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/blood-type/A")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "BloodBank", "blood-type:A", null);
    }

    @Test
    @DisplayName("기록을 못 남기면 혈액형별 응답에 데이터가 없다")
    void bloodBankByTypeFailsClosed() throws Exception {
        // given
        doReturn(List.of(new BloodBankResponse())).when(bloodBankService).getBloodBanksByBloodType("A");
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/blood-bank/blood-type/A")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("사유가 너무 길면 검사별 검사 결과도 400이다")
    void resultByExaminationLongReasonIs400() throws Exception {
        // given
        doReturn(List.of(new ExaminationResultResponse())).when(resultService).getResultsByExamination(4L);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/result/examination/4").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }
}
