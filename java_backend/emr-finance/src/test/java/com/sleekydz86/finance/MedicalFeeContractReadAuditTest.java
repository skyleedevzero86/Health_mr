package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.contract.controller.ContractRelayController;
import com.sleekydz86.finance.contract.dto.ContractRelayDetailResponse;
import com.sleekydz86.finance.contract.dto.ContractRelayResponse;
import com.sleekydz86.finance.contract.service.ContractRelayService;
import com.sleekydz86.finance.medicalfee.controller.MedicalFeeController;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeDetailResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeResponse;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeStatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class MedicalFeeContractReadAuditTest {

    private AuditService auditService;
    private MedicalFeeRepository medicalFeeRepository;
    private MedicalFeeService medicalFeeService;
    private ContractRelayService contractRelayService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        medicalFeeRepository = mock(MedicalFeeRepository.class);
        medicalFeeService = spy(new MedicalFeeService(medicalFeeRepository, null, null, null, null, null, null, auditService, null));
        contractRelayService = spy(new ContractRelayService(null, null, null, auditService));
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
                        new MedicalFeeController(medicalFeeService, mock(MedicalFeeStatisticsService.class),
                                mock(ExcelExportService.class), medicalFeeRepository,
                                mock(com.sleekydz86.finance.payment.service.PaymentCoverageService.class)),
                        new ContractRelayController(contractRelayService))
                .setCustomArgumentResolvers(authUser, new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void leaveInstitution() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("진료비 상세를 읽으면 기록이 한 줄 남는다")
    void medicalFeeDetailWritesOneRecord() throws Exception {
        // given
        doReturn(mock(MedicalFeeDetailResponse.class)).when(medicalFeeService).getMedicalFeeDetailById(3L);

        // when
        MvcResult result = mockMvc.perform(get("/api/medicalfee/3").param("reason", "수납 확인")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "MedicalFee", "3", "수납 확인");
    }

    @Test
    @DisplayName("없는 진료비는 404이고 기록이 남지 않는다")
    void missingMedicalFeeWritesNoRecord() throws Exception {
        // given
        doThrow(new NotFoundException("진료비를 찾을 수 없습니다.")).when(medicalFeeService).getMedicalFeeDetailById(3L);

        // when
        MvcResult result = mockMvc.perform(get("/api/medicalfee/3")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("NOT_FOUND 진료비를 찾을 수 없습니다.");
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("진료비 목록과 진료별과 합계는 기준이 기록 대상에 남는다")
    void medicalFeeListsRecordCriteria() throws Exception {
        // given
        doReturn(new PageImpl<MedicalFeeResponse>(List.of())).when(medicalFeeService).getAllMedicalFees(any());
        doReturn(List.<MedicalFeeResponse>of()).when(medicalFeeService).getMedicalFeesByTreatmentId(6L);
        doReturn(1000L).when(medicalFeeService).getTotalMedicalFeeByTreatmentId(6L);

        // when
        mockMvc.perform(get("/api/medicalfee")).andReturn();
        mockMvc.perform(get("/api/medicalfee/treatment/6")).andReturn();
        mockMvc.perform(get("/api/medicalfee/treatment/6/total")).andReturn();

        // then
        verify(auditService).logRead(9L, "MedicalFee", "all", null);
        verify(auditService).logRead(9L, "MedicalFee", "treatment:6", null);
        verify(auditService).logRead(9L, "MedicalFee", "treatment:6:total", null);
    }

    @Test
    @DisplayName("진료비 내보내기는 조건이 기록 대상에 남는다")
    void medicalFeeExportRecordsCriteria() throws Exception {
        // given
        TenantContext.setTenantId("T001");
        when(medicalFeeRepository.findByTreatmentEntity_InttCd("T001")).thenReturn(List.<MedicalFeeEntity>of());
        when(medicalFeeRepository.findByMedicalTypeEntity_MedicalTypeIdAndTreatmentEntity_InttCd(2L, "T001"))
                .thenReturn(List.<MedicalFeeEntity>of());

        // when
        mockMvc.perform(get("/api/medicalfee/export")).andReturn();
        mockMvc.perform(get("/api/medicalfee/export").param("medicalTypeId", "2")).andReturn();
        medicalFeeService.readMedicalFeesForExport(9L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 13), 2L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "MedicalFee", "export:all", null);
        verify(auditService, times(1)).logRead(9L, "MedicalFee", "export:type:2", null);
        verify(auditService, times(1)).logRead(9L, "MedicalFee", "export:date-range:2026-12-01~2026-12-13:type:2", null);
    }

    @Test
    @DisplayName("기록을 못 남기면 진료비 응답에 데이터가 없다")
    void medicalFeeFailsClosed() throws Exception {
        // given
        doReturn(List.<MedicalFeeResponse>of()).when(medicalFeeService).getMedicalFeesByTreatmentId(6L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/medicalfee/treatment/6")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("계약 연결 상세를 읽으면 기록이 한 줄 남는다")
    void contractRelayDetailWritesOneRecord() throws Exception {
        // given
        doReturn(mock(ContractRelayDetailResponse.class)).when(contractRelayService).getContractRelayDetailById(4L);

        // when
        MvcResult result = mockMvc.perform(get("/api/contract/relay/4")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "ContractRelay", "4", null);
    }

    @Test
    @DisplayName("계약 연결 목록과 환자별과 활성과 계약 코드별은 기준이 기록 대상에 남는다")
    void contractRelayListsRecordCriteria() throws Exception {
        // given
        doReturn(new PageImpl<ContractRelayResponse>(List.of())).when(contractRelayService).getAllContractRelays(any());
        doReturn(List.<ContractRelayResponse>of()).when(contractRelayService).getContractRelaysByPatientNo(100L);
        doReturn(List.<ContractRelayResponse>of()).when(contractRelayService).getActiveContractRelaysByPatientNo(100L);
        doReturn(new PageImpl<ContractRelayResponse>(List.of())).when(contractRelayService).getContractRelaysByContractCode(any(), any());

        // when
        mockMvc.perform(get("/api/contract/relay")).andReturn();
        mockMvc.perform(get("/api/contract/relay/patient/100")).andReturn();
        mockMvc.perform(get("/api/contract/relay/patient/100/active")).andReturn();
        mockMvc.perform(get("/api/contract/relay/contract/7")).andReturn();

        // then
        verify(auditService).logRead(9L, "ContractRelay", "all", null);
        verify(auditService).logRead(9L, "ContractRelay", "patient:100", null);
        verify(auditService).logRead(9L, "ContractRelay", "patient:100:active", null);
        verify(auditService).logRead(9L, "ContractRelay", "contract:7", null);
    }

    @Test
    @DisplayName("사유가 너무 길면 계약 연결 조회도 400이다")
    void contractRelayLongReasonIs400() throws Exception {
        // given
        doReturn(List.<ContractRelayResponse>of()).when(contractRelayService).getContractRelaysByPatientNo(100L);
        doThrow(new ValidationException("사유는 200자 이하여야 합니다.")).when(auditService).logRead(any(), any(), any(), any());

        // when
        MvcResult result = mockMvc.perform(get("/api/contract/relay/patient/100").param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 사유는 200자 이하여야 합니다.");
    }
}
