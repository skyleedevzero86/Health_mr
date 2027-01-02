package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.reservation.dto.ReservationExportRow;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.emrclinical.checkin.controller.CheckInController;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.reservation.controller.ReservationController;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.ResponseEntity;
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

class ReservationCheckInReadAuditTest {

    private static final Pageable PAGE = PageRequest.of(0, 20);

    private AuditService auditService;
    private ReservationService reservationService;
    private CheckInService checkInService;
    private ReservationEntity reservation;
    private CheckInEntity checkIn;
    private Page<ReservationEntity> page;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        reservationService = spy(new ReservationService(null, null, null, null, null, null, auditService, null, null));
        checkInService = spy(new CheckInService(null, null, null, null, auditService, null, null, null, null, null));
        reservation = mock(ReservationEntity.class);
        checkIn = mock(CheckInEntity.class);
        page = new PageImpl<>(List.of(reservation));
    }

    @Test
    @DisplayName("예약 상세를 읽으면 기록이 한 줄 남는다")
    void reservationDetailWritesOneRecord() {
        // given
        doReturn(reservation).when(reservationService).getReservationById(5L);

        // when
        reservationService.readReservationById(9L, 5L, "예약 확인");

        // then
        verify(auditService, times(1)).logRead(9L, "Reservation", "5", "예약 확인");
    }

    @Test
    @DisplayName("환자별과 상태별과 전체 예약은 기준이 기록 대상에 남는다")
    void reservationListReadsRecordCriteria() {
        // given
        ReservationStatus status = ReservationStatus.values()[0];
        doReturn(page).when(reservationService).getReservationsByPatientNo(100L, PAGE);
        doReturn(page).when(reservationService).getReservationsByStatus(status, PAGE);
        doReturn(page).when(reservationService).getAllReservations(PAGE);

        // when
        reservationService.readReservationsByPatientNo(9L, 100L, PAGE, null);
        reservationService.readReservationsByStatus(9L, status, PAGE, null);
        reservationService.readAllReservations(9L, PAGE, null);

        // then
        verify(auditService).logRead(9L, "Reservation", "patient:100", null);
        verify(auditService).logRead(9L, "Reservation", "status:" + status, null);
        verify(auditService).logRead(9L, "Reservation", "all", null);
    }

    @Test
    @DisplayName("날짜와 날짜 범위와 오늘과 의사별 예약은 기준이 기록 대상에 남는다")
    void reservationDateReadsRecordCriteria() {
        // given
        LocalDate day = LocalDate.of(2026, 12, 13);
        LocalDate end = LocalDate.of(2026, 12, 20);
        doReturn(List.of(reservation)).when(reservationService).getReservationsByDate(day);
        doReturn(List.of(reservation)).when(reservationService).getReservationsByDateRange(day, end);
        doReturn(List.of(reservation)).when(reservationService).getTodayReservations();
        doReturn(List.of(reservation)).when(reservationService).getReservationsByDoctor(3L, day);
        doReturn(List.of(reservation)).when(reservationService).getReservationsByDoctor(3L, null);

        // when
        reservationService.readReservationsByDate(9L, day, null);
        reservationService.readReservationsByDateRange(9L, day, end, null);
        reservationService.readTodayReservations(9L, null);
        reservationService.readReservationsByDoctor(9L, 3L, day, null);
        reservationService.readReservationsByDoctor(9L, 3L, null, null);

        // then
        verify(auditService).logRead(9L, "Reservation", "date:2026-12-13", null);
        verify(auditService).logRead(9L, "Reservation", "date-range:2026-12-13~2026-12-20", null);
        verify(auditService).logRead(9L, "Reservation", "today", null);
        verify(auditService).logRead(9L, "Reservation", "doctor:3:date:2026-12-13", null);
        verify(auditService).logRead(9L, "Reservation", "doctor:3", null);
    }

    @Test
    @DisplayName("내보내기는 가지마다 그 조건만 저장소에 넘기고 export 표시가 붙은 기록을 한 줄씩 남긴다")
    void exportRecordsAreMarked() {
        // given
        ReservationRepository repository = mock(ReservationRepository.class);
        ReservationService exporter = new ReservationService(repository, mock(PatientService.class), null, null, null, null, auditService, null, null);
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 13);

        // when
        inInstitution(() -> {
            exporter.exportReservations(9L, 100L, start, end, null, row -> { });
            exporter.exportReservations(9L, null, start, end, null, row -> { });
            exporter.exportReservations(9L, null, null, null, "정기 점검", row -> { });
        });

        // then
        verify(auditService).logRead(9L, "Reservation", "export:patient:100", null);
        verify(auditService).logRead(9L, "Reservation", "export:date-range:2026-12-01~2026-12-13", null);
        verify(auditService).logRead(9L, "Reservation", "export:all", "정기 점검");
        verify(repository).findExportRows(eq("T001"), eq(100L), eq(0L), any());
        verify(repository).findExportRowsByPeriod(eq("T001"), eq(start.atStartOfDay()), eq(DayEnd.of(end)), eq(0L), any());
        verify(repository).findExportRows(eq("T001"), eq(null), eq(0L), any());
        verify(auditService, times(3)).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("내보내기는 500줄씩 마지막 번호 뒤부터 읽어 모두 순서대로 넘기고 그 뒤에 기록한다")
    void exportReadsInChunks() {
        // given
        ReservationRepository repository = mock(ReservationRepository.class);
        ReservationService exporter = new ReservationService(repository, mock(PatientService.class), null, null, null, null, auditService, null, null);
        List<ReservationExportRow> first = java.util.stream.LongStream.rangeClosed(1, 500).mapToObj(ReservationCheckInReadAuditTest::row).toList();
        when(repository.findExportRows(any(), any(), eq(0L), any())).thenReturn(first);
        when(repository.findExportRows(any(), any(), eq(500L), any())).thenReturn(List.of(row(501L)));
        List<ReservationExportRow> written = new java.util.ArrayList<>();

        // when
        inInstitution(() -> exporter.exportReservations(9L, null, null, null, null, rows -> {
            verify(auditService, never()).logRead(any(), any(), any(), any());
            written.add(rows);
        }));

        // then
        assertThat(written).hasSize(501).startsWith(first.get(0)).endsWith(row(501L));
        verify(auditService, times(1)).logRead(9L, "Reservation", "export:all", null);
    }

    private static ReservationExportRow row(long id) {
        return new ReservationExportRow(id, null, "이가온", java.time.LocalDateTime.of(2026, 12, 1, 9, 0), null, null);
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
    @DisplayName("기록을 못 남기면 예약을 돌려주지 않는다")
    void reservationAuditFailureBlocksRead() {
        // given
        doReturn(page).when(reservationService).getReservationsByPatientNo(100L, PAGE);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = catchThrowable(() -> reservationService.readReservationsByPatientNo(9L, 100L, PAGE, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("사유가 너무 길면 예약 조회 응답이 400이다")
    void reservationLongReasonIs400() throws Exception {
        // given
        ReservationService mockedService = mock(ReservationService.class);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다."))
                .when(mockedService).readReservationsByPatientNo(any(), any(), any(), any());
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
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ReservationController(mockedService, null, mock(com.sleekydz86.emrclinical.checkin.service.DoctorLeaves.class), null))
                .setCustomArgumentResolvers(authUser, new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        // when
        MvcResult result = mockMvc.perform(get("/api/reservation/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }

    @Test
    @DisplayName("접수를 읽으면 기록이 한 줄 남는다")
    void checkInDetailWritesOneRecord() {
        // given
        doReturn(checkIn).when(checkInService).getCheckInById(5L);

        // when
        checkInService.readCheckInById(9L, 5L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "CheckIn", "5", null);
    }

    @Test
    @DisplayName("환자별 접수를 읽으면 기록이 한 줄 남는다")
    void checkInByPatientWritesOneRecord() {
        // given
        doReturn(List.of(checkIn)).when(checkInService).getCheckInsByPatientNo(100L);

        // when
        checkInService.readCheckInsByPatientNo(9L, 100L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "CheckIn", "patient:100", null);
    }

    @Test
    @DisplayName("없는 접수는 예외이고 기록이 남지 않는다")
    void missingCheckInWritesNoRecord() {
        // given
        doThrow(new NotFoundException("접수를 찾을 수 없습니다.")).when(checkInService).getCheckInById(7L);

        // when
        Throwable thrown = catchThrowable(() -> checkInService.readCheckInById(9L, 7L, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("환자 번호 없이 접수 목록을 부르면 빈 목록이고 조회 기록 호출도 없다")
    void checkInListWithoutPatientReturnsEmpty() {
        // given
        CheckInService mockedService = mock(CheckInService.class);
        CheckInController controller = new CheckInController(mockedService, null, null, null, null, null,
                mock(com.sleekydz86.emrclinical.checkin.service.CheckInLeaves.class));

        // when
        ResponseEntity<?> response = controller.getCheckIns(9L, null, null);

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat((List<?>) response.getBody()).isEmpty();
        verify(mockedService, never()).readCheckInsByPatientNo(any(), any(), any());
    }
}
