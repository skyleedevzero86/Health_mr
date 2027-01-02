package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentExportRow;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.emrclinical.treatment.controller.TreatmentController;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class TreatmentReadAuditTest {

    private static final Pageable PAGE = PageRequest.of(0, 20);

    private AuditService auditService;
    private TreatmentService service;
    private TreatmentEntity treatment;
    private Page<TreatmentEntity> page;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        service = spy(new TreatmentService(null, null, null, null, null, null, null, null, null, null, null, null, auditService, null, null));
        treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(5L);
        page = new PageImpl<>(List.of(treatment));
    }

    @Test
    @DisplayName("진료 상세를 읽으면 기록이 한 줄 남는다")
    void detailWritesOneRecord() {
        // given
        doReturn(treatment).when(service).getTreatmentById(5L);

        // when
        TreatmentEntity result = service.readTreatmentById(9L, 5L, "조제 확인");

        // then
        assertThat(result).isSameAs(treatment);
        verify(auditService, times(1)).logRead(9L, "Treatment", "5", "조제 확인");
    }

    @Test
    @DisplayName("접수별 진료를 읽으면 접수 번호가 아니라 진료 번호로 기록이 남는다")
    void byCheckInRecordsTreatmentId() {
        // given
        doReturn(treatment).when(service).getTreatmentByCheckInId(77L);

        // when
        service.readTreatmentByCheckInId(9L, 77L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "Treatment", "5", null);
    }

    @Test
    @DisplayName("환자별 진료을 읽으면 기록이 한 줄 남는다")
    void byPatientWritesOneRecord() {
        // given
        doReturn(page).when(service).getTreatmentsByPatientNo(100L, PAGE);

        // when
        service.readTreatmentsByPatientNo(9L, 100L, PAGE, null);

        // then
        verify(auditService, times(1)).logRead(9L, "Treatment", "patient:100", null);
    }

    @Test
    @DisplayName("의사별과 상태별과 종류별과 전체 조회는 기준이 기록 대상에 남는다")
    void listReadsRecordCriteria() {
        // given
        TreatmentStatus status = TreatmentStatus.values()[0];
        TreatmentType type = TreatmentType.values()[0];
        doReturn(page).when(service).getTreatmentsByDoctor(3L, PAGE);
        doReturn(page).when(service).getTreatmentsByStatus(status, PAGE);
        doReturn(page).when(service).getTreatmentsByType(type, PAGE);
        doReturn(page).when(service).getAllTreatments(PAGE);

        // when
        service.readTreatmentsByDoctor(9L, 3L, PAGE, null);
        service.readTreatmentsByStatus(9L, status, PAGE, null);
        service.readTreatmentsByType(9L, type, PAGE, null);
        service.readAllTreatments(9L, PAGE, null);

        // then
        verify(auditService).logRead(9L, "Treatment", "doctor:3", null);
        verify(auditService).logRead(9L, "Treatment", "status:" + status, null);
        verify(auditService).logRead(9L, "Treatment", "type:" + type, null);
        verify(auditService).logRead(9L, "Treatment", "all", null);
    }

    @Test
    @DisplayName("날짜 범위와 오늘 조회는 기준이 기록 대상에 남는다")
    void dateReadsRecordCriteria() {
        // given
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 13);
        doReturn(List.of(treatment)).when(service).getTreatmentsByDateRange(start, end);
        doReturn(List.of(treatment)).when(service).getTodayTreatments();

        // when
        service.readTreatmentsByDateRange(9L, start, end, null);
        service.readTodayTreatments(9L, null);

        // then
        verify(auditService).logRead(9L, "Treatment", "date-range:2026-12-01~2026-12-13", null);
        verify(auditService).logRead(9L, "Treatment", "today", null);
    }

    @Test
    @DisplayName("내보내기는 가지마다 그 조건만 저장소에 넘기고 export 표시가 붙은 기록을 한 줄씩 남긴다")
    void exportRecordsAreMarked() {
        // given
        TreatmentRepository repository = mock(TreatmentRepository.class);
        TreatmentService exporter = new TreatmentService(repository, null, mock(PatientService.class), mock(UserService.class), null, null, null, null, null, null, null, null, auditService, null, null);
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        inInstitution(() -> {
            exporter.exportTreatments(9L, 100L, 3L, start, end, null, row -> { });
            exporter.exportTreatments(9L, null, 3L, start, end, null, row -> { });
            exporter.exportTreatments(9L, null, null, start, end, null, row -> { });
            exporter.exportTreatments(9L, null, null, null, null, "정기 점검", row -> { });
        });

        // then
        verify(auditService).logRead(9L, "Treatment", "export:patient:100", null);
        verify(auditService).logRead(9L, "Treatment", "export:doctor:3", null);
        verify(auditService).logRead(9L, "Treatment", "export:date-range:2026-12-01~2026-12-13", null);
        verify(auditService).logRead(9L, "Treatment", "export:all", "정기 점검");
        verify(repository).findExportRows(eq("T001"), eq(100L), eq(null), eq(null), eq(null), eq(0L), any());
        verify(repository).findExportRows(eq("T001"), eq(null), eq(3L), eq(null), eq(null), eq(0L), any());
        verify(repository).findExportRows(eq("T001"), eq(null), eq(null), eq(start.atStartOfDay()), eq(DayEnd.of(end)), eq(0L), any());
        verify(repository).findExportRows(eq("T001"), eq(null), eq(null), eq(null), eq(null), eq(0L), any());
        verify(auditService, times(4)).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("내보내기는 500줄씩 마지막 번호 뒤부터 읽어 모두 순서대로 넘기고 그 뒤에 기록한다")
    void exportReadsInChunks() {
        // given
        TreatmentRepository repository = mock(TreatmentRepository.class);
        TreatmentService exporter = new TreatmentService(repository, null, mock(PatientService.class), mock(UserService.class), null, null, null, null, null, null, null, null, auditService, null, null);
        List<TreatmentExportRow> first = java.util.stream.LongStream.rangeClosed(1, 500).mapToObj(TreatmentReadAuditTest::row).toList();
        when(repository.findExportRows(any(), any(), any(), any(), any(), eq(0L), any())).thenReturn(first);
        when(repository.findExportRows(any(), any(), any(), any(), any(), eq(500L), any())).thenReturn(List.of(row(501L)));
        List<TreatmentExportRow> written = new java.util.ArrayList<>();

        // when
        inInstitution(() -> exporter.exportTreatments(9L, null, null, null, null, null, rows -> {
            verify(auditService, never()).logRead(any(), any(), any(), any());
            written.add(rows);
        }));

        // then
        assertThat(written).hasSize(501).startsWith(first.get(0)).endsWith(row(501L));
        verify(auditService, times(1)).logRead(9L, "Treatment", "export:all", null);
    }

    private static TreatmentExportRow row(long id) {
        return new TreatmentExportRow(id, 100L, "이가온", "박하준", java.time.LocalDateTime.of(2026, 12, 1, 9, 0), null, null, null);
    }

    private static void inInstitution(Runnable work) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        try {
            work.run();
        } finally {
            TenantContext.clear();
        }
    }

    @Test
    @DisplayName("없는 진료은 예외이고 기록이 남지 않는다")
    void missingTreatmentWritesNoRecord() {
        // given
        doThrow(new NotFoundException("진료을 찾을 수 없습니다.")).when(service).getTreatmentById(7L);

        // when
        Throwable thrown = catchThrowable(() -> service.readTreatmentById(9L, 7L, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 진료을 돌려주지 않는다")
    void auditFailureBlocksRead() {
        // given
        doReturn(page).when(service).getTreatmentsByPatientNo(100L, PAGE);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = catchThrowable(() -> service.readTreatmentsByPatientNo(9L, 100L, PAGE, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("사유가 너무 길면 진료 조회 응답이 400이다")
    void longReasonIs400() throws Exception {
        // given
        TreatmentService mockedService = mock(TreatmentService.class);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다."))
                .when(mockedService).readTreatmentsByPatientNo(any(), any(), any(), any());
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
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new TreatmentController(mockedService, null, null))
                .setCustomArgumentResolvers(authUser, new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        // when
        MvcResult result = mockMvc.perform(get("/api/treatment/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }
}
