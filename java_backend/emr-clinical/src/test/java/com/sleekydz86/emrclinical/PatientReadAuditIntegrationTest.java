package com.sleekydz86.emrclinical;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.patient.controller.PatientController;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@Transactional
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientReadAuditIntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(9300001);
    private static final long USER_ID = 77L;
    private static final String PATIENT_NAME = "감사조회환자";

    @Autowired
    private PatientController patientController;

    @Autowired
    private PatientRepository patientRepository;

    @MockitoSpyBean
    private AuditRepository auditRepository;

    @Autowired
    private AuthInterceptor authInterceptor;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    private MockMvc mockMvc;
    private PatientEntity patient;

    @BeforeEach
    void setUp() {
        HandlerMethodArgumentResolver authUser = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(org.springframework.core.MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthUser.class);
            }

            @Override
            public Object resolveArgument(org.springframework.core.MethodParameter parameter,
                                          org.springframework.web.method.support.ModelAndViewContainer mavContainer,
                                          org.springframework.web.context.request.NativeWebRequest webRequest,
                                          org.springframework.web.bind.support.WebDataBinderFactory binderFactory) {
                return USER_ID;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(patientController)
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        long seq = SEQ.getAndIncrement();
        patient = patientRepository.save(PatientEntity.builder()
                .patientNo(PatientNumber.of(seq))
                .patientName(PATIENT_NAME)
                .patientRrn(ResidentRegistrationNumber.of("900101-1234567"))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("read-audit-" + seq + "@example.com"))
                .patientTel(PhoneNumber.of("010-7777-" + String.format("%04d", seq % 10000)))
                .isForeign(false)
                .build());
    }

    @Test
    @DisplayName("POST 상세 조회 시 READ 감사 로그가 정확히 1건 저장된다")
    void postDetailWritesExactlyOneAuditRow() throws Exception {
        // given
        String patientNo = String.valueOf(patient.getPatientNoValue());

        // when
        mockMvc.perform(post("/api/patient/detail").param("patientNo", patientNo).param("reason", "외래 진료"))
                .andReturn();

        // then
        List<AuditEntity> rows = auditRepository.findAll().stream()
                .filter(a -> "Patient".equals(a.getEntityType()) && patientNo.equals(a.getEntityId()))
                .toList();
        assertThat(rows).hasSize(1);
        AuditEntity row = rows.get(0);
        assertThat(row.getActionType()).isEqualTo("READ");
        assertThat(row.getUserId()).isEqualTo(USER_ID);
        assertThat(row.getReason()).isEqualTo("외래 진료");
        assertThat(row.getOutcome()).isEqualTo("SUCCESS");
        assertThat(row.getCreatedAt()).isNotNull();
        assertThat(row.getBeforeData()).isNull();
        assertThat(row.getAfterData()).isNull();
    }

    @Test
    @DisplayName("GET 상세 조회 시 READ 감사 로그가 정확히 1건 저장되고 reason을 생략하면 NULL이다")
    void getDetailWritesExactlyOneAuditRowWithoutReason() throws Exception {
        // given
        String patientNo = String.valueOf(patient.getPatientNoValue());

        // when
        MvcResult result = mockMvc.perform(get("/api/patient/{patientNo}", patientNo)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<AuditEntity> rows = auditRepository.findAll().stream()
                .filter(a -> "Patient".equals(a.getEntityType()) && patientNo.equals(a.getEntityId()))
                .toList();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getReason()).isNull();
    }

    @Test
    @DisplayName("감사 저장이 실패하면 응답은 에러이고 본문에 환자 정보가 없다 (fail-closed)")
    void auditFailureFailsReadAndLeaksNothing() throws Exception {
        // given
        doThrow(new RuntimeException("audit store down")).when(auditRepository).save(any(AuditEntity.class));
        String patientNo = String.valueOf(patient.getPatientNoValue());

        // when
        List<MvcResult> results = List.of(
                mockMvc.perform(post("/api/patient/detail").param("patientNo", patientNo)).andReturn(),
                mockMvc.perform(get("/api/patient/{patientNo}", patientNo)).andReturn());

        // then
        for (MvcResult result : results) {
            String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(result.getResponse().getStatus()).isGreaterThanOrEqualTo(500);
            assertThat(body).doesNotContain(PATIENT_NAME);
            assertThat(body).doesNotContain("900101");
            assertThat(body).doesNotContain("010-7777");
        }
    }

    @Test
    @DisplayName("환자가 없으면(404) 감사 로그를 남기지 않는다")
    void notFoundWritesNoAuditRow() throws Exception {
        // given
        long before = auditRepository.count();

        // when
        MvcResult result = mockMvc.perform(get("/api/patient/{patientNo}", "999999999")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("NOT_FOUND 환자를 찾을 수 없습니다. PatientNo: 999999999");
        assertThat(auditRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("reason이 200자를 넘으면 400이고 감사 로그가 생기지 않는다")
    void tooLongReasonIsRejected() throws Exception {
        // given
        long before = auditRepository.count();
        String patientNo = String.valueOf(patient.getPatientNoValue());

        // when
        MvcResult result = mockMvc.perform(get("/api/patient/{patientNo}", patientNo)
                .param("reason", "가".repeat(201))).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 조회 사유는 200자 이하여야 합니다.");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(PATIENT_NAME);
        assertThat(auditRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("권한이 없는 역할은 두 조회 경로 모두 403이고 감사 로그가 생기지 않는다")
    void unauthorizedRoleIsRejectedOnBothPaths() throws Exception {
        // given
        long before = auditRepository.count();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_GUEST"))));
        HandlerMethod post = new HandlerMethod(patientController,
                PatientController.class.getMethod("detailPatient", Long.class, Long.class, String.class));
        HandlerMethod getByNo = new HandlerMethod(patientController,
                PatientController.class.getMethod("getPatientByNo", Long.class, Long.class, String.class));
        MockHttpServletResponse postResponse = new MockHttpServletResponse();
        MockHttpServletResponse getResponse = new MockHttpServletResponse();

        // when
        boolean postAllowed = authInterceptor.preHandle(new MockHttpServletRequest("POST", "/api/patient/detail"), postResponse, post);
        boolean getAllowed = authInterceptor.preHandle(new MockHttpServletRequest("GET", "/api/patient/1"), getResponse, getByNo);
        SecurityContextHolder.clearContext();

        // then
        assertThat(postAllowed).isFalse();
        assertThat(getAllowed).isFalse();
        assertThat(postResponse.getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(postResponse.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), postResponse.getErrorMessage()))
                .isEqualTo("본문 없음 권한이 없습니다.");
        assertThat(getResponse.getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(getResponse.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), getResponse.getErrorMessage()))
                .isEqualTo("본문 없음 권한이 없습니다.");
        assertThat(auditRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("감사 로그를 고치거나 지우는 경로가 없다")
    void noMappingExposesAuditLog() {
        // given
        List<String> mappedPaths = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> patternsOf(info).stream())
                .toList();

        // when
        List<String> auditPaths = mappedPaths.stream()
                .filter(path -> path.toLowerCase().contains("audit"))
                .toList();

        // then
        assertThat(auditPaths).isEmpty();
    }

    private static List<String> patternsOf(RequestMappingInfo info) {
        return info.getPathPatternsCondition() == null
                ? List.of()
                : info.getPathPatternsCondition().getPatternValues().stream().toList();
    }
}
