package com.sleekydz86.finance;

import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.type.DepartmentType;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentCancelRequest;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.entity.PaymentTransactionEntity;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.repository.PaymentTransactionRepository;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIf("com.sleekydz86.finance.MySqlTestTarget#available")
class MySqlConcurrencyIntegrationTest {

    private static final AtomicLong SEQUENCE = new AtomicLong(9100001);
    private static final String TEST_INSTITUTION = "T001";

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        MySqlTestTarget.register(registry);
    }

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @MockitoBean
    private TreatmentCompletedEventListener treatmentCompletedEventListener;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private TreatmentService treatmentService;

    @Autowired
    private TreatmentRepository treatmentRepository;

    @Autowired
    private PrescriptionService prescriptionService;

    @Autowired
    private PrescriptionRepository prescriptionRepository;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @MockitoBean
    private com.sleekydz86.finance.permission.grant.FinancePermissionService financePermissionService;

    @Autowired
    private PaymentController paymentController;

    @Autowired
    private com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService diagnosisCertificateService;

    @Autowired
    private com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository diagnosisCertificateRepository;

    @Autowired
    private com.sleekydz86.emrclinical.diagnosis.repository.KcdCodeRepository kcdCodeRepository;

    @Autowired
    private AuditRepository auditRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private UserInstitutionRepository userInstitutionRepository;

    @BeforeEach
    void simulateUnavailableRedis() {
        enterTenant();
        when(distributedLockService.tryLock(anyString(), anyLong(), anyLong()))
                .thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        when(idempotencyService.getPreviousResult(anyString(), any()))
                .thenReturn(null);
        when(idempotencyService.checkAndSet(anyString(), anyLong()))
                .thenReturn(false);
        doThrow(new DataAccessResourceFailureException("redis unavailable"))
                .when(idempotencyService).saveResult(anyString(), any(), anyLong());
        when(redisTemplate.opsForValue())
                .thenThrow(new DataAccessResourceFailureException("redis unavailable"));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private static void enterTenant() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(TEST_INSTITUTION));
        TenantContext.setTenantId(TEST_INSTITUTION);
    }

    private static ExecutorService tenantExecutor() {
        return tenantExecutor(2);
    }

    private static ExecutorService tenantExecutor(int threads) {
        return Executors.newFixedThreadPool(threads, task -> new Thread(() -> {
            enterTenant();
            try {
                task.run();
            } finally {
                TenantContext.clear();
            }
        }));
    }

    @Test
    @DisplayName("다른 기관 번호로 수납 완료를 시도하면 찾을 수 없음이고 결제 상태와 금액과 승인 정보가 그대로다")
    void completingPaymentOfOtherInstitutionLeavesPaymentUntouched() {
        // given
        Fixture fixture = createFixture();
        PaymentEntity payment = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
        authenticate(fixture.doctor().getId());
        Long paymentId = payment.getPaymentId();

        // when
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T002"));
        TenantContext.setTenantId("T002");
        Throwable thrown = catchThrowable(() -> paymentService.completePayment(paymentId, completeRequest()));
        enterTenant();

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.NotFoundException.class);
        PaymentEntity after = paymentRepository.findDetailByIdAndInttCd(paymentId, TEST_INSTITUTION).orElseThrow();
        assertThat(after.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(after.getPaymentRemainMoney().getValue()).isEqualTo(10000L);
        assertThat(after.getPaymentCurrentMoney().getValue()).isEqualTo(0L);
        assertThat(after.getApprovalNumber()).isNull();
        assertThat(after.getCardCompany()).isNull();
        List<AuditEntity> successAudits = auditRepository.findAll().stream()
                .filter(audit -> audit.getUserId().equals(fixture.doctor().getId()))
                .filter(audit -> "PaymentService".equals(audit.getEntityType()))
                .filter(audit -> "UPDATE".equals(audit.getActionType()))
                .filter(audit -> "SUCCESS".equals(audit.getOutcome()))
                .toList();
        assertThat(successAudits).isEmpty();
    }

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("다른 기관 현재 기관으로 갱신 문장을 직접 실행하면 갱신 건수가 0 이고 롤백 전에도 행이 그대로다")
    void markPaidUpdateStatementDoesNotTouchOtherInstitutionRow() {
        // given
        Fixture fixture = createFixture();
        PaymentEntity payment = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
        Long paymentId = payment.getPaymentId();
        var template = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T002"));
        TenantContext.setTenantId("T002");

        // when
        int[] updatedAndStatusInsideTransaction = new int[2];
        template.executeWithoutResult(status -> {
            updatedAndStatusInsideTransaction[0] = paymentRepository.markPaidIfOpen(
                    paymentId, PaymentStatus.PAID, com.sleekydz86.finance.type.PaymentMethod.CARD, "other", "card",
                    LocalDateTime.now(), List.of(PaymentStatus.UNPAID, PaymentStatus.PARTIAL), "T002", 10000L, 10000L);
            updatedAndStatusInsideTransaction[1] = paymentRepository.findById(paymentId)
                    .map(found -> found.getPaymentStatus() == PaymentStatus.PAID ? 1 : 0).orElse(-1);
            status.setRollbackOnly();
        });
        enterTenant();

        // then
        assertThat(updatedAndStatusInsideTransaction[0]).isZero();
        assertThat(updatedAndStatusInsideTransaction[1]).isZero();
        assertThat(paymentRepository.findDetailByIdAndInttCd(paymentId, TEST_INSTITUTION).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.UNPAID);
    }

    @ParameterizedTest(name = "확인한 본인부담 {0} 확인한 미수 잔액 {1}")
    @CsvSource({"9999, 10000", "10000, 9999", ", 10000", "10000, ", ", "})
    @DisplayName("확인한 금액이 없거나 다르면 같은 기관에서 갱신 문장을 직접 실행해도 갱신 건수가 0 이다")
    void markPaidUpdateStatementNeedsConfirmedAmount(Long confirmedSelfPay, Long confirmedRemainMoney) {
        // given
        Fixture fixture = createFixture();
        Long paymentId = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L).getPaymentId();
        var template = new org.springframework.transaction.support.TransactionTemplate(transactionManager);

        // when
        Integer updated = template.execute(status -> paymentRepository.markPaidIfOpen(
                paymentId, PaymentStatus.PAID, PaymentMethod.CASH, null, null, LocalDateTime.now(),
                List.of(PaymentStatus.UNPAID, PaymentStatus.PARTIAL), TEST_INSTITUTION, confirmedSelfPay, confirmedRemainMoney));

        // then
        assertThat(updated).isZero();
        assertThat(paymentRepository.findDetailByIdAndInttCd(paymentId, TEST_INSTITUTION).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.UNPAID);
    }

    @Test
    @DisplayName("같은 기관 수납 완료는 상태와 금액이 바뀌고 성공 감사 기록이 남는다")
    void completingPaymentOfSameInstitutionChangesPaymentAndWritesAudit() {
        // given
        Fixture fixture = createFixture();
        PaymentEntity payment = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
        authenticate(fixture.doctor().getId());

        // when
        PaymentResponse response = paymentService.completePayment(payment.getPaymentId(), completeRequest());

        // then
        assertThat(response.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        PaymentEntity after = paymentRepository.findDetailByIdAndInttCd(payment.getPaymentId(), TEST_INSTITUTION).orElseThrow();
        assertThat(after.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(after.getPaymentRemainMoney().getValue()).isEqualTo(0L);
        assertThat(after.getPaymentCurrentMoney().getValue()).isEqualTo(10000L);
        assertThat(after.getApprovalNumber()).isEqualTo("approval");
        long successAudits = auditRepository.findAll().stream()
                .filter(audit -> audit.getUserId().equals(fixture.doctor().getId()))
                .filter(audit -> "PaymentService".equals(audit.getEntityType()))
                .filter(audit -> "UPDATE".equals(audit.getActionType()))
                .filter(audit -> "SUCCESS".equals(audit.getOutcome()))
                .count();
        assertThat(successAudits).isEqualTo(1L);
    }

    private com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest certificateRequest(Fixture fixture) {
        if (kcdCodeRepository.findByCode("J00").isEmpty()) {
            kcdCodeRepository.saveAndFlush(com.sleekydz86.emrclinical.diagnosis.entity.KcdCodeEntity.builder()
                    .code("J00").nameKorean("급성 비인두염").build());
        }
        var request = new com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest();
        request.setPatientId(fixture.patient().getPatientNoValue());
        request.setDoctorId(fixture.doctor().getId());
        request.setKcdCode("J00");
        request.setDiagnosisName("급성 비인두염");
        request.setDiagnosisDate(java.time.LocalDate.now());
        return request;
    }

    @Test
    @DisplayName("진단서 번호는 현재 기관 날짜 순번 형식이고 일반 의사 발급은 기관 코드가 채워진다")
    void doctorIssuedCertificateCarriesInstitutionAndNumberFormat() {
        // given
        Fixture fixture = createFixtureWithoutTreatment();

        // when
        var certificate = diagnosisCertificateService.issue(fixture.doctor().getId(), certificateRequest(fixture));

        // then
        assertThat(certificate.getCertificateNumber())
                .matches("DC-" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-\\d{4}");
        assertThat(certificate.getInttCd()).isEqualTo(TEST_INSTITUTION);
    }

    @Test
    @DisplayName("관리자는 진단서를 발급할 수 없고 병원이 확인된 저장은 같은 번호가 막히며 병원 없이 직접 넣은 행만 통과한다")
    void adminCannotIssueAndSelectedInstitutionRowsAreConstrained() {
        // given
        Fixture fixture = createFixtureWithoutTreatment();
        var first = diagnosisCertificateService.issue(fixture.doctor().getId(), certificateRequest(fixture));
        java.util.function.Supplier<com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity> sameNumber = () ->
                com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.builder()
                        .certificateNumber(first.getCertificateNumber())
                        .patient(first.getPatient()).doctor(first.getDoctor()).kcdCode(first.getKcdCode())
                        .diagnosisName("중복 번호 확인").diagnosisDate(java.time.LocalDate.now())
                        .issuedAt(java.time.LocalDateTime.now()).build();

        // when
        TenantContext.setAdmin(true);
        Throwable adminIssue = org.assertj.core.api.Assertions.catchThrowable(
                () -> diagnosisCertificateService.issue(fixture.doctor().getId(), certificateRequest(fixture)));
        Throwable sameInstitution = org.assertj.core.api.Assertions.catchThrowable(
                () -> diagnosisCertificateRepository.saveAndFlush(sameNumber.get()));
        TenantContext.setTenantId(null);
        var duplicate = diagnosisCertificateRepository.saveAndFlush(sameNumber.get());
        TenantContext.setAdmin(false);
        TenantContext.setTenantId(TEST_INSTITUTION);

        // then
        assertThat(first.getInttCd()).isEqualTo(TEST_INSTITUTION);
        assertThat(adminIssue).isInstanceOf(com.sleekydz86.core.common.exception.custom.ForbiddenException.class);
        assertThat(sameInstitution).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(duplicate.getInttCd()).isNull();
        assertThat(duplicate.getCertificateNumber()).isEqualTo(first.getCertificateNumber());
        assertThat(duplicate.getCertificateId()).isNotEqualTo(first.getCertificateId());
    }

    @Test
    @DisplayName("기관 코드가 있는 같은 번호는 복합 유일 제약이 막는다")
    void sameInstitutionAndNumberIsRejectedByUniqueConstraint() {
        // given
        Fixture fixture = createFixtureWithoutTreatment();
        var first = diagnosisCertificateService.issue(fixture.doctor().getId(), certificateRequest(fixture));

        // when
        Throwable thrown = catchThrowable(() -> diagnosisCertificateRepository.saveAndFlush(
                com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.builder()
                        .certificateNumber(first.getCertificateNumber())
                        .patient(first.getPatient()).doctor(first.getDoctor()).kcdCode(first.getKcdCode())
                        .diagnosisName("중복 번호 확인").diagnosisDate(java.time.LocalDate.now())
                        .issuedAt(java.time.LocalDateTime.now()).build()));

        // then
        assertThat(thrown).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("concurrent payment completion changes state once and retry is already processed")
    void concurrentPaymentCompletionIsAppliedOnce() throws Exception {
        // given
        Fixture fixture = createFixture();
        PaymentEntity payment = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
        PaymentCompleteRequest request = completeRequest();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        // when
        List<PaymentResponse> responses;
        try (ExecutorService executor = tenantExecutor()) {
            Future<PaymentResponse> first = executor.submit(() -> completeTogether(payment.getPaymentId(), request, ready, start));
            Future<PaymentResponse> second = executor.submit(() -> completeTogether(payment.getPaymentId(), request, ready, start));
            ready.await();
            start.countDown();
            responses = List.of(first.get(), second.get());
        }

        // then
        assertThat(responses).allMatch(response -> response.getPaymentStatus() == PaymentStatus.PAID);
        assertThat(responses.stream().filter(PaymentResponse::isAlreadyProcessed)).hasSize(1);
        assertThat(responses.stream().filter(response -> !response.isAlreadyProcessed())).hasSize(1);
        PaymentResponse retry = paymentService.completePayment(payment.getPaymentId(), request);
        assertThat(retry.isAlreadyProcessed()).isTrue();
        ResponseEntity<Map<String, Object>> apiRetry = paymentController.completePayment(payment.getPaymentId(), request, 1L);
        assertThat(apiRetry.getStatusCode().value()).isEqualTo(200);
        assertThat(((PaymentResponse) apiRetry.getBody().get("data")).isAlreadyProcessed()).isTrue();
    }

    @Test
    @DisplayName("concurrent treatment creation for one check-in stores one treatment")
    void concurrentTreatmentCreationStoresOneTreatment() throws Exception {
        // given
        Fixture fixture = createFixtureWithoutTreatment();
        TreatmentCreateRequest request = treatmentRequest(fixture.checkIn(), fixture.doctor(), fixture.department());
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        int success = 0;
        int duplicate = 0;

        // when
        try (ExecutorService executor = tenantExecutor()) {
            Future<TreatmentEntity> first = executor.submit(() -> createTreatmentTogether(request, ready, start));
            Future<TreatmentEntity> second = executor.submit(() -> createTreatmentTogether(request, ready, start));
            ready.await();
            start.countDown();
            for (Future<TreatmentEntity> future : List.of(first, second)) {
                try {
                    future.get();
                    success++;
                } catch (ExecutionException exception) {
                    assertThat(exception.getCause()).isInstanceOf(DuplicateException.class);
                    duplicate++;
                }
            }
        }

        // then
        assertThat(success).isEqualTo(1);
        assertThat(duplicate).isEqualTo(1);
        assertThat(treatmentRepository.findByCheckInEntity_CheckInId(fixture.checkIn().getCheckInId())).hasSize(1);
    }

    @Test
    @DisplayName("duplicate check-in is rejected and cancelled check-in frees the slot")
    void duplicateCheckInRuleUsesActiveSlot() {
        // given
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CheckInEntity first = checkInService.createCheckIn(patient.getPatientNoValue(), doctor.getId(), department.getId());

        // when
        Throwable duplicate = catchThrowable(() -> checkInService.createCheckIn(
                patient.getPatientNoValue(), doctor.getId(), department.getId()));
        checkInService.cancelCheckIn(first.getCheckInId());
        CheckInEntity replacement = checkInService.createCheckIn(
                patient.getPatientNoValue(), doctor.getId(), department.getId());

        // then
        assertThat(duplicate).isInstanceOf(DuplicateException.class);
        assertThat(replacement.getCheckInStatus()).isEqualTo(CheckInStatus.PENDING);
    }

    @Test
    @DisplayName("cancellation guards reject invalid states and full refund succeeds")
    void cancellationRulesAndFullRefund() {
        // given
        Fixture completedFixture = createFixture();

        // when
        // then
        assertThatThrownBy(() -> checkInService.cancelCheckIn(completedFixture.checkIn().getCheckInId()))
                .isInstanceOf(BusinessException.class);

        // given
        treatmentService.startTreatment(completedFixture.treatment().getTreatmentId());
        treatmentService.completeTreatment(completedFixture.treatment().getTreatmentDoc().getId(),
                completedFixture.treatment().getTreatmentId(), latest());

        // when
        // then
        assertThatThrownBy(() -> treatmentService.cancelTreatment(1L, completedFixture.treatment().getTreatmentId(), "cancel"))
                .isInstanceOf(BusinessException.class);

        // given
        Fixture paidFixture = createFixture();
        PaymentEntity paid = savePayment(paidFixture.treatment(), paidFixture.patient(), PaymentStatus.PAID, 10000L, 0L);

        // when
        // then
        assertThatThrownBy(() -> treatmentService.cancelTreatment(1L, paidFixture.treatment().getTreatmentId(), "cancel"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> paymentService.cancelPayment(paid.getPaymentId(), new PaymentCancelRequest("cancel")))
                .isInstanceOf(BusinessException.class);

        // given
        Fixture unpaidFixture = createFixture();
        PaymentEntity unpaid = savePayment(unpaidFixture.treatment(), unpaidFixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);

        // when
        treatmentService.cancelTreatment(1L, unpaidFixture.treatment().getTreatmentId(), "cancel");

        // then
        assertThat(treatmentService.getTreatmentById(unpaidFixture.treatment().getTreatmentId()).getTreatmentStatus())
                .isEqualTo(TreatmentStatus.CANCELLED);
        assertThatThrownBy(() -> paymentService.refundPayment(
                unpaid.getPaymentId(), new PaymentRefundRequest(10000L, PaymentMethod.CASH), "refund-unpaid-0001"))
                .isInstanceOf(BusinessException.class);

        // when
        PaymentResponse refunded = paymentService.refundPayment(
                paid.getPaymentId(), new PaymentRefundRequest(10000L, PaymentMethod.CASH), "refund-paid-0001");

        // then
        assertThat(refunded.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(refunded.getPaymentCurrentMoney()).isZero();

        // given
        Fixture prescriptionFixture = createFixture();
        PrescriptionEntity prescription = saveDispensedPrescription(prescriptionFixture);

        // when
        // then
        assertThatThrownBy(() -> prescriptionService.cancelPrescription(7L, prescription.getPrescriptionId(), "cancel"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("rolled back request writes fail audit only and personal fields are removed")
    void rollbackAuditIsFailOnlyAndPersonalDataIsRemoved() {
        // given
        Fixture fixture = createFixture();
        PaymentEntity paid = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.PAID, 10000L, 0L);
        authenticate(fixture.doctor().getId());

        // when
        // then
        assertThatThrownBy(() -> paymentService.cancelPayment(paid.getPaymentId(), new PaymentCancelRequest("cancel")))
                .isInstanceOf(BusinessException.class);

        List<AuditEntity> requestAudits = auditRepository.findAll().stream()
                .filter(audit -> audit.getUserId().equals(fixture.doctor().getId()))
                .filter(audit -> "PaymentService".equals(audit.getEntityType()))
                .filter(audit -> "DELETE".equals(audit.getActionType()))
                .toList();
        assertThat(requestAudits).extracting(AuditEntity::getOutcome).contains("FAIL").doesNotContain("SUCCESS");

        // when
        auditService.logAudit(
                fixture.doctor().getId(),
                "UPDATE",
                "Patient",
                fixture.patient().getPatientNoValue().toString(),
                null,
                Map.of(
                        "patientName", "sensitive-name",
                        "patientRrn", "900101-1234567",
                        "patientTel", "010-0000-0000",
                        "safeField", "kept"),
                null,
                null,
                "SUCCESS");
        AuditEntity sanitized = auditRepository.findAll().stream()
                .filter(audit -> "Patient".equals(audit.getEntityType()))
                .reduce((first, second) -> second)
                .orElseThrow();

        // then
        assertThat(sanitized.getAfterData())
                .contains("safeField")
                .doesNotContain("sensitive-name", "900101-1234567", "010-0000-0000");
    }

    @Test
    @DisplayName("concurrent check-in for one patient day and department stores one check-in")
    void concurrentCheckInStoresOneCheckIn() throws Exception {
        // given
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        int success = 0;
        List<Throwable> failures = new ArrayList<>();

        // when
        try (ExecutorService executor = tenantExecutor()) {
            Future<CheckInEntity> first = executor.submit(() -> createCheckInTogether(
                    patient.getPatientNoValue(), doctor.getId(), department.getId(), ready, start));
            Future<CheckInEntity> second = executor.submit(() -> createCheckInTogether(
                    patient.getPatientNoValue(), doctor.getId(), department.getId(), ready, start));
            ready.await();
            start.countDown();
            for (Future<CheckInEntity> future : List.of(first, second)) {
                try {
                    future.get();
                    success++;
                } catch (ExecutionException exception) {
                    failures.add(exception.getCause());
                }
            }
        }

        // then
        assertThat(success).isEqualTo(1);
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0)).isInstanceOf(DuplicateException.class);
        assertThat(checkInService.getCheckInsByPatientNo(patient.getPatientNoValue())).hasSize(1);
    }

    @Test
    @DisplayName("concurrent complete and cancel of one unpaid payment never both succeed")
    void concurrentCompleteAndCancelNeverBothSucceed() throws Exception {
        // given
        int rounds = 10;
        List<String> violations = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            Fixture fixture = createFixture();
            PaymentEntity payment = savePayment(
                    fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
            Long paymentId = payment.getPaymentId();
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            boolean completed;
            boolean cancelled;
            try (ExecutorService executor = tenantExecutor()) {
                Future<PaymentResponse> complete = executor.submit(
                        () -> completeTogether(paymentId, completeRequest(), ready, start));
                Future<PaymentResponse> cancel = executor.submit(
                        () -> cancelTogether(paymentId, ready, start));
                ready.await();
                start.countDown();
                completed = succeeded(complete);
                cancelled = succeeded(cancel);
            }
            PaymentStatus finalStatus = paymentRepository.findById(paymentId).orElseThrow().getPaymentStatus();
            if (completed == cancelled
                    || (completed && finalStatus != PaymentStatus.PAID)
                    || (cancelled && finalStatus != PaymentStatus.CANCELLED)) {
                violations.add("round=" + round + " completed=" + completed
                        + " cancelled=" + cancelled + " finalStatus=" + finalStatus);
            }
        }

        // then
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("접수 완료와 취소가 겹쳐도 취소는 항상 이기고 취소된 접수가 완료로 되살아나지 않는다")
    void concurrentCheckInCompleteAndCancelAlwaysEndsCancelled() throws Exception {
        // given
        int rounds = 10;
        List<String> violations = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            PatientEntity patient = savePatient();
            DepartmentEntity department = saveDepartment();
            UserEntity doctor = saveDoctor(department);
            Long checkInId = checkInService.createCheckIn(
                    patient.getPatientNoValue(), doctor.getId(), department.getId()).getCheckInId();
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            boolean completed;
            boolean cancelled;
            try (ExecutorService executor = tenantExecutor()) {
                Future<CheckInEntity> complete = executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return checkInService.completeCheckIn(checkInId);
                });
                Future<CheckInEntity> cancel = executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return checkInService.cancelCheckIn(checkInId);
                });
                ready.await();
                start.countDown();
                completed = succeeded(complete);
                cancelled = succeeded(cancel);
            }
            CheckInEntity last = checkInService.getCheckInById(checkInId);
            CheckInStatus finalStatus = last.getCheckInStatus();
            Throwable completeAgain = catchThrowable(() -> checkInService.completeCheckIn(checkInId));
            if (!cancelled || finalStatus != CheckInStatus.CANCELLED || last.getDupSlot() != null
                    || !(completeAgain instanceof BusinessException)) {
                violations.add("round=" + round + " completed=" + completed
                        + " cancelled=" + cancelled + " finalStatus=" + finalStatus);
            }
        }

        // then
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("concurrent partial payment and cancel of one unpaid payment never both succeed")
    void concurrentPartialPaymentAndCancelNeverBothSucceed() throws Exception {
        // given
        int rounds = 10;
        List<String> violations = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            Fixture fixture = createFixture();
            PaymentEntity payment = savePayment(
                    fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L);
            Long paymentId = payment.getPaymentId();
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            boolean partiallyPaid;
            boolean cancelled;
            try (ExecutorService executor = tenantExecutor()) {
                Future<PaymentResponse> partial = executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return paymentService.updatePayment(paymentId, new PaymentUpdateRequest(3000L, PaymentMethod.CARD, 10000L, 10000L));
                });
                Future<PaymentResponse> cancel = executor.submit(() -> cancelTogether(paymentId, ready, start));
                ready.await();
                start.countDown();
                partiallyPaid = succeeded(partial);
                cancelled = succeeded(cancel);
            }
            PaymentEntity stored = paymentRepository.findById(paymentId).orElseThrow();
            PaymentStatus finalStatus = stored.getPaymentStatus();
            long currentMoney = stored.getPaymentCurrentMoneyValue();
            if (partiallyPaid == cancelled
                    || (partiallyPaid && (finalStatus != PaymentStatus.PARTIAL || currentMoney != 3000L))
                    || (cancelled && (finalStatus != PaymentStatus.CANCELLED || currentMoney != 0L))) {
                violations.add("round=" + round + " partiallyPaid=" + partiallyPaid + " cancelled=" + cancelled
                        + " finalStatus=" + finalStatus + " currentMoney=" + currentMoney);
            }
        }

        // then
        assertThat(violations).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"일부 수납만 서른 개, false", "완료와 일부 수납이 섞여 서른 개, true"})
    @DisplayName("잠금 서버가 끊겨 DB 만으로 지켜야 할 때도 같은 금액을 확인한 요청 서른 개가 겹치면 한 건만 돈을 받는다")
    void sameConfirmedAmountCollectsOnceWithoutLockServer(String kind, boolean mixed) throws Exception {
        // given
        int count = 30;
        Fixture fixture = createFixture();
        Long paymentId = savePayment(fixture.treatment(), fixture.patient(), PaymentStatus.UNPAID, 0L, 10000L).getPaymentId();
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PaymentResponse>> requests = new ArrayList<>();

        // when
        try (ExecutorService executor = tenantExecutor(count)) {
            for (int i = 0; i < count; i++) {
                boolean complete = mixed && i % 2 == 0;
                requests.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return complete ? paymentService.completePayment(paymentId, completeRequest())
                            : paymentService.updatePayment(paymentId, new PaymentUpdateRequest(3000L, PaymentMethod.CARD, 10000L, 10000L));
                }));
            }
            ready.await();
            start.countDown();
        }
        List<PaymentTransactionEntity> receipts = paymentTransactionRepository.findByPaymentIdOrderByTransactionId(paymentId);
        Long received = paymentRepository.findById(paymentId).orElseThrow().getPaymentCurrentMoneyValue();

        // then
        assertThat(requests).filteredOn(request -> request.state() == Future.State.FAILED)
                .allSatisfy(request -> assertThat(request.exceptionNow()).isInstanceOf(BaseException.class));
        assertThat(receipts).extracting(PaymentTransactionEntity::getAmount).containsExactly(received);
        assertThat(received).isIn(mixed ? List.of(3000L, 10000L) : List.of(3000L));
    }

    private boolean succeeded(Future<?> future) throws InterruptedException {
        try {
            future.get();
            return true;
        } catch (ExecutionException exception) {
            return false;
        }
    }

    private CheckInEntity createCheckInTogether(
            Long patientNo,
            Long userId,
            Long departmentId,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return checkInService.createCheckIn(patientNo, userId, departmentId);
    }

    private PaymentResponse cancelTogether(
            Long paymentId,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return paymentService.cancelPayment(paymentId, new PaymentCancelRequest("cancel"));
    }

    private PaymentResponse completeTogether(
            Long paymentId,
            PaymentCompleteRequest request,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return paymentService.completePayment(paymentId, request);
    }

    @Test
    @DisplayName("요청 정보 없이 두 진료의 수납을 등록해도 각자의 수납이 만들어진다")
    void registrationWithoutRequestHeaderCreatesOwnPayment() {
        // given
        org.mockito.Mockito.doReturn(org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class))
                .when(redisTemplate).opsForValue();
        Fixture first = createCompletedTreatmentFixture();
        Fixture second = createCompletedTreatmentFixture();

        // when
        PaymentResponse firstPayment = paymentService.registerPayment(registerRequest(first));
        PaymentResponse secondPayment = paymentService.registerPayment(registerRequest(second));

        // then
        assertThat(secondPayment.getTreatmentId()).isEqualTo(second.treatment().getTreatmentId());
        assertThat(secondPayment.getPaymentId()).isNotEqualTo(firstPayment.getPaymentId());
    }

    @Test
    @DisplayName("수납을 완료하면 받은 금액은 총금액이 아니라 본인부담금이다")
    void completionRecordsSelfPayAsReceived() {
        // given
        Fixture fixture = createFixture();
        PaymentEntity payment = paymentRepository.saveAndFlush(PaymentEntity.builder()
                .treatmentEntity(fixture.treatment())
                .patientEntity(fixture.patient())
                .paymentStatus(PaymentStatus.UNPAID)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(3000L))
                .paymentInsuranceMoney(Money.of(7000L))
                .paymentCurrentMoney(Money.zero())
                .paymentAmount(Money.zero())
                .paymentRemainMoney(Money.of(3000L))
                .paymentMethod(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.now())
                .build());

        PaymentCompleteRequest request = completeRequest();
        request.setConfirmedSelfPay(3000L);
        request.setConfirmedRemainMoney(3000L);

        // when
        PaymentResponse paid = paymentService.completePayment(payment.getPaymentId(), request);

        // then
        assertThat(paid.getPaymentCurrentMoney()).isEqualTo(3000L);
        assertThat(paid.getPaymentRemainMoney()).isZero();
    }

    private PaymentRegisterRequest registerRequest(Fixture fixture) {
        PaymentRegisterRequest request = new PaymentRegisterRequest();
        request.setTreatmentId(fixture.treatment().getTreatmentId());
        request.setPaymentMethod(PaymentMethod.CASH);
        return request;
    }

    private Fixture createCompletedTreatmentFixture() {
        Fixture fixture = createFixture();
        treatmentService.startTreatment(fixture.treatment().getTreatmentId());
        treatmentService.completeTreatment(fixture.treatment().getTreatmentDoc().getId(),
                fixture.treatment().getTreatmentId(), latest());
        return fixture;
    }

    private TreatmentEntity createTreatmentTogether(
            TreatmentCreateRequest request,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return treatmentService.createTreatment(request);
    }

    private Fixture createFixture() {
        Fixture fixture = createFixtureWithoutTreatment();
        TreatmentEntity treatment = treatmentService.createTreatment(
                treatmentRequest(fixture.checkIn(), fixture.doctor(), fixture.department()));
        return new Fixture(fixture.patient(), fixture.doctor(), fixture.department(), fixture.checkIn(), treatment);
    }

    private Fixture createFixtureWithoutTreatment() {
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CheckInEntity checkIn = checkInService.createCheckIn(
                patient.getPatientNoValue(), doctor.getId(), department.getId());
        CheckInEntity completed = checkInService.completeCheckIn(checkIn.getCheckInId());
        return new Fixture(patient, doctor, department, completed, null);
    }

    private TreatmentCreateRequest treatmentRequest(
            CheckInEntity checkIn,
            UserEntity doctor,
            DepartmentEntity department) {
        TreatmentCreateRequest request = new TreatmentCreateRequest();
        request.setTreatmentType(TreatmentType.OUTPATIENT);
        request.setDoctorId(doctor.getId());
        request.setCheckInId(checkIn.getCheckInId());
        request.setPatientNo(checkIn.getPatientEntity().getPatientNoValue());
        request.setDepartmentId(department.getId());
        return request;
    }

    private PaymentCompleteRequest completeRequest() {
        PaymentCompleteRequest request = new PaymentCompleteRequest();
        request.setPaymentMethod(PaymentMethod.CARD);
        request.setApprovalNumber("approval");
        request.setCardCompany("test-card");
        request.setConfirmedSelfPay(10000L);
        request.setConfirmedRemainMoney(10000L);
        return request;
    }

    private PaymentEntity savePayment(
            TreatmentEntity treatment,
            PatientEntity patient,
            PaymentStatus status,
            long current,
            long remain) {
        return paymentRepository.saveAndFlush(PaymentEntity.builder()
                .treatmentEntity(treatment)
                .patientEntity(patient)
                .paymentStatus(status)
                .paymentTotalAmount(Money.of(10000L))
                .paymentSelfPay(Money.of(10000L))
                .paymentInsuranceMoney(Money.zero())
                .paymentCurrentMoney(Money.of(current))
                .paymentAmount(Money.zero())
                .paymentRemainMoney(Money.of(remain))
                .paymentMethod(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.now())
                .build());
    }

    private PrescriptionEntity saveDispensedPrescription(Fixture fixture) {
        PrescriptionItemCreateRequest item = new PrescriptionItemCreateRequest();
        item.setDrugCode("TEST001");
        item.setDrugName("test-drug");
        item.setDosage("after meal");
        item.setDose("one");
        item.setFrequency(1);
        item.setDays(1);
        item.setTotalQuantity(1);
        item.setUnit("tablet");
        PrescriptionCreateRequest request = new PrescriptionCreateRequest();
        request.setTreatmentId(fixture.treatment().getTreatmentId());
        request.setPatientNo(fixture.patient().getPatientNoValue());
        request.setPrescriptionDocId(fixture.doctor().getId());
        request.setPrescriptionType(PrescriptionType.OUTPATIENT);
        request.setPrescriptionItems(List.of(item));
        PrescriptionEntity prescription = prescriptionService.registerPrescription(request);
        prescription.prescribe();
        prescriptionRepository.saveAndFlush(prescription);
        prescriptionService.dispensePrescription(fixture.doctor().getId(), prescription.getPrescriptionId());
        return prescriptionService.getPrescriptionById(prescription.getPrescriptionId());
    }

    private PatientEntity savePatient() {
        long sequence = SEQUENCE.getAndIncrement();
        return patientRepository.saveAndFlush(PatientEntity.builder()
                .patientNo(PatientNumber.of(sequence))
                .patientName("patient-" + sequence)
                .patientRrn(ResidentRegistrationNumber.of("900101-" + sequence))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("patient" + sequence + "@example.com"))
                .patientTel(PhoneNumber.of("010-" + String.format("%04d", sequence % 10000) + "-1000"))
                .isForeign(false)
                .build());
    }

    private DepartmentEntity saveDepartment() {
        long sequence = SEQUENCE.getAndIncrement();
        return departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("D" + sequence)
                .name("department-" + sequence)
                .type(DepartmentType.CLINICAL)
                .build());
    }

    private UserEntity saveDoctor(DepartmentEntity department) {
        UserEntity doctor = newDoctor(department);
        InstitutionEntity institution = institutionRepository.findByInstitutionCode(TEST_INSTITUTION)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(TEST_INSTITUTION)
                        .institutionName("test-institution")
                        .build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder()
                .user(doctor)
                .institution(institution)
                .isPrimary(true)
                .build());
        return doctor;
    }

    private UserEntity newDoctor(DepartmentEntity department) {
        long sequence = SEQUENCE.getAndIncrement();
        return userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("doctor" + sequence))
                .password(Password.fromEncrypted("encoded-password"))
                .name("doctor-" + sequence)
                .gender(Gender.MALE)
                .email(Email.of("doctor" + sequence + "@example.com"))
                .telNum(PhoneNumber.of("010-2000-" + String.format("%04d", sequence % 10000)))
                .department(department)
                .build());
    }

    private void authenticate(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                userId.toString(),
                "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private record Fixture(
            PatientEntity patient,
            UserEntity doctor,
            DepartmentEntity department,
            CheckInEntity checkIn,
            TreatmentEntity treatment) {
    }

    private static TreatmentCompleteRequest latest() {
        TreatmentCompleteRequest request = new TreatmentCompleteRequest();
        request.setRevisionNo(0);
        return request;
    }
}
