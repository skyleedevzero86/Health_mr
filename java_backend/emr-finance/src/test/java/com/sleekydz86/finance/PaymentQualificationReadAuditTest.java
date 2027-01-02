package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentCalculationResult;
import com.sleekydz86.finance.payment.dto.PaymentDetailResponse;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.qualification.controller.QualificationController;
import com.sleekydz86.finance.qualification.dto.HealthInsuranceResponse;
import com.sleekydz86.finance.qualification.service.QualificationService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

class PaymentQualificationReadAuditTest {

    private AuditService auditService;
    private PaymentService paymentService;
    private PaymentRepository paymentRepository;
    private QualificationService qualificationService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        paymentRepository = mock(PaymentRepository.class);
        paymentService = spy(new PaymentService(paymentRepository, null, null, null, null, null, null, null, auditService, null, null));
        qualificationService = spy(new QualificationService(WebClient.builder(), mock(com.sleekydz86.domain.patient.service.PatientService.class), null, auditService, "http://localhost"));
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
                        new PaymentController(paymentService, mock(PaymentStatisticsService.class), new ExcelExportService(), paymentRepository,
                                mock(com.sleekydz86.finance.payment.service.PaymentRegistrationService.class),
                                mock(com.sleekydz86.finance.permission.grant.FinancePermissionService.class),
                                mock(com.sleekydz86.finance.payment.service.PaymentBasisGate.class)))
                .setCustomArgumentResolvers(authUser, new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("결제 상세를 읽으면 기록이 한 줄 남는다")
    void paymentDetailWritesOneRecord() throws Exception {
        // given
        doReturn(mock(PaymentDetailResponse.class)).when(paymentService).getPaymentDetailById(5L);

        // when
        MvcResult result = mockMvc.perform(get("/api/payment/5").param("reason", "수납 확인")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "Payment", "5", "수납 확인");
    }

    @Test
    @DisplayName("없는 결제는 404이고 기록이 남지 않는다")
    void missingPaymentWritesNoRecord() throws Exception {
        // given
        doThrow(new NotFoundException("결제를 찾을 수 없습니다.")).when(paymentService).getPaymentDetailById(5L);

        // when
        MvcResult result = mockMvc.perform(get("/api/payment/5")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("NOT_FOUND 결제를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("환자별과 진료별과 미수 결제는 기준이 기록 대상에 남는다")
    void patientTreatmentUnpaidRecordCriteria() throws Exception {
        // given
        doReturn(new PageImpl<PaymentResponse>(List.of())).when(paymentService).getPaymentsByPatientNo(any(), any());
        doReturn(mock(PaymentResponse.class)).when(paymentService).getPaymentByTreatmentId(6L);
        doReturn(List.<PaymentResponse>of()).when(paymentService).getUnpaidPaymentsByPatientNo(100L);

        // when
        mockMvc.perform(get("/api/payment/patient/100")).andReturn();
        mockMvc.perform(get("/api/payment/treatment/6")).andReturn();
        mockMvc.perform(get("/api/payment/patient/100/unpaid")).andReturn();

        // then
        verify(auditService).logRead(9L, "Payment", "patient:100", null);
        verify(auditService).logRead(9L, "Payment", "treatment:6", null);
        verify(auditService).logRead(9L, "Payment", "patient:100:unpaid", null);
    }

    @Test
    @DisplayName("결제 목록은 조건에 따라 환자와 상태와 전체가 기록 대상에 남는다")
    void listRecordsPatientStatusOrAll() throws Exception {
        // given
        doReturn(new PageImpl<PaymentResponse>(List.of())).when(paymentService).getPaymentsByPatientNo(any(), any());
        doReturn(new PageImpl<PaymentResponse>(List.of())).when(paymentService).getPaymentsByStatus(any(), any());
        doReturn(new PageImpl<PaymentResponse>(List.of())).when(paymentService).getAllPayments(any());

        // when
        mockMvc.perform(get("/api/payment").param("patientNo", "100")).andReturn();
        mockMvc.perform(get("/api/payment").param("status", "PAID")).andReturn();
        mockMvc.perform(get("/api/payment")).andReturn();

        // then
        verify(auditService).logRead(9L, "Payment", "patient:100", null);
        verify(auditService).logRead(9L, "Payment", "status:PAID", null);
        verify(auditService).logRead(9L, "Payment", "all", null);
    }

    @Test
    @DisplayName("상태별과 기간별과 오늘 결제는 기준이 기록 대상에 남는다")
    void statusDateRangeTodayRecordCriteria() throws Exception {
        // given
        doReturn(new PageImpl<PaymentResponse>(List.of())).when(paymentService).getPaymentsByStatus(any(), any());
        doReturn(List.<PaymentResponse>of()).when(paymentService).getPaymentsByDateRange(any(), any());
        doReturn(List.<PaymentResponse>of()).when(paymentService).getTodayPayments();

        // when
        mockMvc.perform(get("/api/payment/status/PAID")).andReturn();
        mockMvc.perform(get("/api/payment/date-range").param("start", "2026-12-01").param("end", "2026-12-13")).andReturn();
        mockMvc.perform(get("/api/payment/today")).andReturn();

        // then
        verify(auditService).logRead(9L, "Payment", "status:PAID", null);
        verify(auditService).logRead(9L, "Payment", "date-range:2026-12-01~2026-12-13", null);
        verify(auditService).logRead(9L, "Payment", "today", null);
    }

    @Test
    @DisplayName("결제 금액 계산도 진료 번호로 기록이 남는다")
    void calculationRecordsTreatment() throws Exception {
        // given
        doReturn(mock(PaymentCalculationResult.class)).when(paymentService).calculatePaymentAmount(6L, 100L);

        // when
        mockMvc.perform(get("/api/payment/calculate").param("treatmentId", "6").param("patientNo", "100")).andReturn();

        // then
        verify(auditService).logRead(9L, "Payment", "calculate:treatment:6", null);
    }

    @Test
    @DisplayName("내보내기는 조건이 기록 대상에 남고 한 번만 기록한다")
    void exportRecordsCriteria() throws Exception {
        // given
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");

        // when
        mockMvc.perform(get("/api/payment/export").param("status", "PAID")).andReturn();
        mockMvc.perform(get("/api/payment/export")).andReturn();
        paymentService.exportPayments(9L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 13), PaymentStatus.PAID, null, row -> { });

        // then
        verify(paymentRepository).findExportRows(eq("T001"), eq(PaymentStatus.PAID), eq(0L), any());
        verify(paymentRepository).findExportRows(eq("T001"), eq(null), eq(0L), any());
        verify(paymentRepository).findExportRowsByPeriod(eq("T001"), eq(PaymentStatus.PAID), eq(LocalDate.of(2026, 12, 1).atStartOfDay()),
                eq(DayEnd.of(LocalDate.of(2026, 12, 13))), eq(0L), any());
        verify(auditService, times(1)).logRead(9L, "Payment", "export:status:PAID", null);
        verify(auditService, times(1)).logRead(9L, "Payment", "export:all", null);
        verify(auditService, times(1)).logRead(9L, "Payment", "export:date-range:2026-12-01~2026-12-13:status:PAID", null);
        com.sleekydz86.core.tenant.TenantContext.clear();
    }

    @Test
    @DisplayName("기록을 못 남기면 결제 응답에 데이터가 없다")
    void paymentFailsClosed() throws Exception {
        // given
        doReturn(List.<PaymentResponse>of()).when(paymentService).getTodayPayments();
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/payment/today")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("사유가 너무 길면 결제 조회도 400이다")
    void paymentLongReasonIs400() throws Exception {
        // given
        doReturn(List.<PaymentResponse>of()).when(paymentService).getTodayPayments();
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/payment/today").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }

    @Test
    @DisplayName("건강보험 자격을 읽으면 기록이 한 줄 남는다")
    void healthInsuranceWritesOneRecord() {
        // given
        doReturn(Mono.just(mock(HealthInsuranceResponse.class))).when(qualificationService).getHealthInsuranceInfo(100L);

        // when
        qualificationService.readHealthInsurance(9L, 100L, "자격 확인").block();

        // then
        verify(auditService, times(1)).logRead(9L, "Qualification", "patient:100:health-insurance", "자격 확인");
    }

    @Test
    @DisplayName("자격 조회가 실패하면 기록이 남지 않는다")
    void failedQualificationWritesNoRecord() {
        // given
        doReturn(Mono.error(new NotFoundException("자격 정보를 찾을 수 없습니다."))).when(qualificationService).getMedicalAssistanceInfo(100L);

        // when
        assertThatThrownBy(() -> qualificationService.readMedicalAssistance(9L, 100L, null).block())
                .isInstanceOf(NotFoundException.class);

        // then
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 자격 조회 응답에 데이터가 없다")
    void qualificationFailsClosed() {
        // given
        doReturn(Mono.just(mock(HealthInsuranceResponse.class))).when(qualificationService).getHealthInsuranceInfo(100L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());
        QualificationController controller = new QualificationController(qualificationService);

        // when
        ResponseEntity<Map<String, Object>> response = controller.getHealthInsurance(9L, 100L, null).block();

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).doesNotContainKey("data");
    }

    @Test
    @DisplayName("기초생활과 전체 자격도 환자 번호로 기록이 남는다")
    void otherQualificationsRecordPatient() {
        // given
        doReturn(Mono.just(mock(com.sleekydz86.finance.qualification.dto.BasicLivelihoodResponse.class)))
                .when(qualificationService).getBasicLivelihoodInfo(100L);
        doReturn(Mono.just(mock(com.sleekydz86.finance.qualification.dto.AllQualificationsResponse.class)))
                .when(qualificationService).getAllQualifications(100L);

        // when
        qualificationService.readBasicLivelihood(9L, 100L, null).block();
        qualificationService.readAllQualifications(9L, 100L, null).block();

        // then
        verify(auditService).logRead(9L, "Qualification", "patient:100:basic-livelihood", null);
        verify(auditService).logRead(9L, "Qualification", "patient:100", null);
    }
}
