package com.sleekydz86.support.examination.journal;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.support.examination.journal.controller.ExaminationJournalController;
import com.sleekydz86.support.examination.journal.controller.ExaminationScheduleController;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleResponse;
import com.sleekydz86.support.examination.journal.service.ExaminationJournalService;
import com.sleekydz86.support.examination.journal.service.ExaminationScheduleService;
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

class JournalScheduleReadAuditTest {

    private AuditService auditService;
    private ExaminationJournalService journalService;
    private ExaminationScheduleService scheduleService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        journalService = spy(new ExaminationJournalService(null, null, null, null, null, null, auditService));
        scheduleService = spy(new ExaminationScheduleService(null, null, null, null, null, auditService));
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
                        new ExaminationJournalController(journalService), new ExaminationScheduleController(scheduleService))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("검사 일지 상세를 읽으면 기록이 한 줄 남는다")
    void journalDetailWritesOneRecord() throws Exception {
        // given
        doReturn(new ExaminationJournalResponse()).when(journalService).getJournal(1L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/journal/1").param("reason", "판독")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ExaminationJournal", "1", "판독");
    }

    @Test
    @DisplayName("환자별과 검사별과 진료별 검사 일지는 기준이 기록 대상에 남는다")
    void journalListsRecordCriteria() throws Exception {
        // given
        doReturn(List.of(new ExaminationJournalResponse())).when(journalService).getJournalsByPatient(100L);
        doReturn(List.of(new ExaminationJournalResponse())).when(journalService).getJournalsByExamination(4L);
        doReturn(List.of(new ExaminationJournalResponse())).when(journalService).getJournalsByTreatment(6L);

        // when
        mockMvc.perform(get("/api/examination/journal/patient/100")).andReturn();
        mockMvc.perform(get("/api/examination/journal/examination/4")).andReturn();
        mockMvc.perform(get("/api/examination/journal/treatment/6")).andReturn();

        // then
        verify(auditService).logRead(9L, "ExaminationJournal", "patient:100", null);
        verify(auditService).logRead(9L, "ExaminationJournal", "examination:4", null);
        verify(auditService).logRead(9L, "ExaminationJournal", "treatment:6", null);
    }

    @Test
    @DisplayName("없는 검사 일지는 404이고 기록이 남지 않는다")
    void missingJournalWritesNoRecord() throws Exception {
        // given
        doThrow(new IllegalArgumentException("검사 일지를 찾을 수 없습니다.")).when(journalService).getJournal(7L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/journal/7")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("코드 없음 검사 일지를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 검사 일지 응답에 데이터가 없다")
    void journalFailsClosed() throws Exception {
        // given
        doReturn(List.of(new ExaminationJournalResponse())).when(journalService).getJournalsByPatient(100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/journal/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("사유가 너무 길면 환자별 검사 일지도 400이다")
    void journalLongReasonIs400() throws Exception {
        // given
        doReturn(List.of(new ExaminationJournalResponse())).when(journalService).getJournalsByPatient(100L);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/journal/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }

    @Test
    @DisplayName("검사 일정 상세를 읽으면 기록이 한 줄 남는다")
    void scheduleDetailWritesOneRecord() throws Exception {
        // given
        doReturn(new ExaminationScheduleResponse()).when(scheduleService).getSchedule(2L);

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/schedule/2")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ExaminationSchedule", "2", null);
    }

    @Test
    @DisplayName("환자별과 검사별 검사 일정은 기준이 기록 대상에 남는다")
    void scheduleListsRecordCriteria() throws Exception {
        // given
        doReturn(List.of(new ExaminationScheduleResponse())).when(scheduleService).getSchedulesByPatient(100L);
        doReturn(List.of(new ExaminationScheduleResponse())).when(scheduleService).getSchedulesByExamination(4L);

        // when
        mockMvc.perform(get("/api/examination/schedule/patient/100")).andReturn();
        mockMvc.perform(get("/api/examination/schedule/examination/4")).andReturn();

        // then
        verify(auditService).logRead(9L, "ExaminationSchedule", "patient:100", null);
        verify(auditService).logRead(9L, "ExaminationSchedule", "examination:4", null);
    }

    @Test
    @DisplayName("날짜별 검사 일정은 날짜가 기록 대상에 남는다")
    void scheduleByDateRecordsDate() {
        // given
        LocalDate day = LocalDate.of(2026, 12, 13);
        doReturn(List.of(new ExaminationScheduleResponse())).when(scheduleService).getSchedulesByDate(day);

        // when
        scheduleService.readSchedulesByDate(9L, day, null);

        // then
        verify(auditService, times(1)).logRead(9L, "ExaminationSchedule", "date:2026-12-13", null);
    }

    @Test
    @DisplayName("기록을 못 남기면 검사 일정 응답에 데이터가 없다")
    void scheduleFailsClosed() throws Exception {
        // given
        doReturn(List.of(new ExaminationScheduleResponse())).when(scheduleService).getSchedulesByPatient(100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/examination/schedule/patient/100")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }
}
