package com.sleekydz86.finance;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.type.DepartmentType;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@Transactional
class PaymentHttpBodyIntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(8500001);

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private com.sleekydz86.finance.qualification.service.QualificationService qualificationService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockitoBean
    private TreatmentCompletedEventListener treatmentCompletedEventListener;

    @MockitoBean
    private com.sleekydz86.finance.permission.grant.FinancePermissionService financePermissionService;

    @Autowired
    private PaymentController paymentController;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private UserInstitutionRepository userInstitutionRepository;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private TreatmentService treatmentService;

    @Autowired
    private AuthInterceptor authInterceptor;

    @Autowired
    private EntityManager entityManager;

    private MockMvc mockMvc;

    @BeforeEach
    void confirmQualification() {
        var qualifications = new com.sleekydz86.finance.qualification.dto.AllQualificationsResponse();
        when(qualificationService.getVerifiedQualifications(anyLong()))
                .thenReturn(reactor.core.publisher.Mono.just(qualifications));
        when(qualificationService.getAllQualifications(anyLong()))
                .thenReturn(reactor.core.publisher.Mono.just(qualifications));
    }

    @BeforeEach
    void setUp() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
        stubInfrastructure();
        mockMvc = MockMvcBuilders.standaloneSetup(paymentController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @org.junit.jupiter.api.AfterEach
    void clearTenant() {
        com.sleekydz86.core.tenant.TenantContext.clear();
    }

    @Test
    @DisplayName("완료 요청에 결제 수단과 확인한 금액을 담아 보내면 200이고 수납이 완료된다")
    void completeWithBodyMarksPaid() throws Exception {
        // given
        PaymentResponse unpaid = createUnpaidPayment("완료본문환자", "cmpdoc1");
        String body = "{\"paymentMethod\":\"CASH\",\"confirmedSelfPay\":" + unpaid.getPaymentSelfPay()
                + ",\"confirmedRemainMoney\":" + unpaid.getPaymentRemainMoney() + "}";

        // when
        MvcResult result = mockMvc.perform(post("/api/payment/" + unpaid.getPaymentId() + "/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result)).contains("\"paymentStatus\":\"PAID\"");
        assertThat(reload(unpaid.getPaymentId()).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    @DisplayName("완료 요청에 결제 수단이 없으면 400이고 상태가 바뀌지 않는다")
    void completeWithoutPaymentMethodIsRejected() throws Exception {
        // given
        PaymentResponse unpaid = createUnpaidPayment("완료거절환자", "cmpdoc2");

        // when
        MvcResult result = mockMvc.perform(post("/api/payment/" + unpaid.getPaymentId() + "/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 입력값 검증에 실패했습니다. [paymentMethod]");
        assertThat(reload(unpaid.getPaymentId()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
    }

    @Test
    @DisplayName("취소 요청에 사유를 담아 보내면 200이고 사유가 저장된다")
    void cancelWithBodyStoresReason() throws Exception {
        // given
        PaymentResponse unpaid = createUnpaidPayment("취소본문환자", "cncdoc1");

        // when
        MvcResult result = mockMvc.perform(post("/api/payment/" + unpaid.getPaymentId() + "/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cancelReason\":\"환자 요청\"}"))
                .andReturn();

        // then
        PaymentEntity reloaded = reload(unpaid.getPaymentId());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(reloaded.getPaymentStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(reloaded.getCancelReason()).isEqualTo("환자 요청");
    }

    @Test
    @DisplayName("취소 요청의 사유가 비어 있으면 400이고 상태가 바뀌지 않는다")
    void cancelWithBlankReasonIsRejected() throws Exception {
        // given
        PaymentResponse unpaid = createUnpaidPayment("취소거절환자", "cncdoc2");

        // when
        MvcResult result = mockMvc.perform(post("/api/payment/" + unpaid.getPaymentId() + "/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cancelReason\":\"   \"}"))
                .andReturn();

        // then
        PaymentEntity reloaded = reload(unpaid.getPaymentId());
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 입력값 검증에 실패했습니다. [cancelReason]");
        assertThat(reloaded.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(reloaded.getCancelReason()).isNull();
    }

    @Test
    @DisplayName("권한이 없는 역할은 완료와 취소 모두 403이고 상태가 바뀌지 않는다")
    void unauthorizedRoleIsRejectedOnCompleteAndCancel() throws Exception {
        // given
        PaymentResponse unpaid = createUnpaidPayment("권한거절환자", "authdoc");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_DOCTOR"))));
        HandlerMethod complete = new HandlerMethod(paymentController,
                PaymentController.class.getMethod("completePayment", Long.class,
                        com.sleekydz86.finance.payment.dto.PaymentCompleteRequest.class, Long.class));
        HandlerMethod cancel = new HandlerMethod(paymentController,
                PaymentController.class.getMethod("cancelPayment", Long.class,
                        com.sleekydz86.finance.payment.dto.PaymentCancelRequest.class, Long.class));
        MockHttpServletResponse completeResponse = new MockHttpServletResponse();
        MockHttpServletResponse cancelResponse = new MockHttpServletResponse();

        // when
        boolean completeAllowed = authInterceptor.preHandle(
                new MockHttpServletRequest("POST", "/api/payment/" + unpaid.getPaymentId() + "/complete"),
                completeResponse, complete);
        boolean cancelAllowed = authInterceptor.preHandle(
                new MockHttpServletRequest("POST", "/api/payment/" + unpaid.getPaymentId() + "/cancel"),
                cancelResponse, cancel);
        SecurityContextHolder.clearContext();

        // then
        assertThat(completeAllowed).isFalse();
        assertThat(cancelAllowed).isFalse();
        assertThat(completeResponse.getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(completeResponse.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), completeResponse.getErrorMessage()))
                .isEqualTo("본문 없음 권한이 없습니다.");
        assertThat(cancelResponse.getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(cancelResponse.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), cancelResponse.getErrorMessage()))
                .isEqualTo("본문 없음 권한이 없습니다.");
        assertThat(reload(unpaid.getPaymentId()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private PaymentEntity reload(Long paymentId) {
        entityManager.flush();
        entityManager.clear();
        return paymentRepository.findById(paymentId).orElseThrow();
    }

    private PaymentResponse createUnpaidPayment(String patientName, String doctorLoginId) {
        PatientEntity patient = savePatient(patientName);
        UserEntity doctor = saveDoctor(doctorLoginId);
        DepartmentEntity department = saveDepartment("H" + SEQ.getAndIncrement(), "수납본문과");
        CheckInEntity pending = checkInService.createCheckIn(
                patient.getPatientNoValue(), doctor.getId(), department.getId());
        CheckInEntity completed = checkInService.completeCheckIn(pending.getCheckInId());

        TreatmentCreateRequest treatmentRequest = new TreatmentCreateRequest();
        treatmentRequest.setTreatmentType(TreatmentType.OUTPATIENT);
        treatmentRequest.setDoctorId(doctor.getId());
        treatmentRequest.setCheckInId(completed.getCheckInId());
        treatmentRequest.setDepartmentId(department.getId());
        TreatmentEntity treatment = treatmentService.createTreatment(treatmentRequest);
        treatmentService.startTreatment(treatment.getTreatmentId());
        treatmentService.completeTreatment(doctor.getId(), treatment.getTreatmentId(), latest());

        PaymentRegisterRequest paymentRequest = new PaymentRegisterRequest();
        paymentRequest.setTreatmentId(treatment.getTreatmentId());
        paymentRequest.setPaymentMethod(PaymentMethod.CASH);
        PaymentResponse payment = paymentService.registerPayment(paymentRequest);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        return payment;
    }

    private void stubInfrastructure() {
        when(distributedLockService.tryLock(anyString(), anyLong(), anyLong())).thenReturn("lock");
        when(distributedLockService.unlock(anyString(), anyString())).thenReturn(true);
        @SuppressWarnings("unchecked")
        ValueOperations<String, Object> ops = Mockito.mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        when(ops.get(any())).thenReturn(null);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> stringOps = Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(stringOps);
        when(stringOps.get(any())).thenReturn(null);
        when(stringOps.setIfAbsent(any(), any(), anyLong(), any())).thenReturn(true);
    }

    private PatientEntity savePatient(String name) {
        long seq = SEQ.getAndIncrement();
        return patientRepository.save(PatientEntity.builder()
                .patientNo(PatientNumber.of(seq))
                .patientName(name)
                .patientRrn(ResidentRegistrationNumber.of("900101-" + String.format("%07d", seq)))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("pb" + seq + "@example.com"))
                .patientTel(PhoneNumber.of("010-" + String.format("%04d", seq % 10000) + "-2000"))
                .isForeign(false)
                .build());
    }

    private UserEntity saveDoctor(String loginId) {
        UserEntity doctor = newDoctor(loginId);
        InstitutionEntity institution = institutionRepository.findByInstitutionCode("T001")
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode("T001")
                        .institutionName("test-institution")
                        .build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder()
                .user(doctor)
                .institution(institution)
                .isPrimary(true)
                .build());
        return doctor;
    }

    private UserEntity newDoctor(String loginId) {
        return userRepository.save(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of(loginId))
                .password(Password.fromEncrypted("encoded-password"))
                .name("진료의")
                .gender(Gender.MALE)
                .email(Email.of(loginId + "@example.com"))
                .telNum(PhoneNumber.of("010-3333-" + String.format("%04d", SEQ.getAndIncrement() % 10000)))
                .build());
    }

    private DepartmentEntity saveDepartment(String code, String name) {
        return departmentRepository.save(DepartmentEntity.builder()
                .code(code)
                .name(name)
                .type(DepartmentType.CLINICAL)
                .build());
    }

    private static TreatmentCompleteRequest latest() {
        TreatmentCompleteRequest request = new TreatmentCompleteRequest();
        request.setRevisionNo(0);
        return request;
    }
}
