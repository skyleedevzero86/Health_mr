package com.sleekydz86.finance;

import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.ai.AiCallException;
import com.sleekydz86.core.ai.AiCallOutcome;
import com.sleekydz86.core.ai.AiDataPolicy;
import com.sleekydz86.core.ai.AiErrorKind;
import com.sleekydz86.core.ai.AiGateway;
import com.sleekydz86.core.ai.AiMetrics;
import com.sleekydz86.core.ai.AiPromptMasker;
import com.sleekydz86.core.ai.AiProperties;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiResult;
import com.sleekydz86.core.ai.AiTask;
import com.sleekydz86.core.ai.AiTextClient;
import com.sleekydz86.core.ai.AiBudgetLedger;
import com.sleekydz86.core.ai.AiBlockReason;
import com.sleekydz86.core.ai.job.AiJobRunner;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import com.sleekydz86.core.ai.ops.AiControlUpdateRequest;
import com.sleekydz86.core.ai.ops.AiOpsAdminService;
import com.sleekydz86.core.ai.ops.AiPayloads;
import com.sleekydz86.core.ai.ops.AiReviewDecisionRequest;
import com.sleekydz86.core.ai.store.JdbcAiBudgetLedger;
import com.sleekydz86.core.ai.store.JdbcAiControlGate;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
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
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.listener.TreatmentCompletedEventListener;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.quality.DataQualityNightlyJob;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class AiOutageAndDataQualityMySqlIntegrationTest {

    private static final AtomicLong SEQUENCE = new AtomicLong(9300001);
    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");
    private static final List<String> AI_MIGRATIONS = List.of(
            "V6__Create_ai_control_table.sql",
            "V7__Create_ai_budget_usage_table.sql",
            "V8__Create_ai_call_record_table.sql",
            "V9__Create_ai_job_run_table.sql",
            "V10__Create_ai_review_item_table.sql");

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("health_mr_ai_flow")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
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
    private InstitutionRepository institutionRepository;

    @Autowired
    private UserInstitutionRepository userInstitutionRepository;

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private TreatmentService treatmentService;

    @Autowired
    private PrescriptionService prescriptionService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private JdbcAiControlGate controlGate;

    @Autowired
    private JdbcAiBudgetLedger ledger;

    @Autowired
    private AiReviewItemService reviewItemService;

    @Autowired
    private DataQualityNightlyJob qualityJob;

    @Autowired
    private AiOpsAdminService adminService;

    @Autowired
    private AiProperties aiProperties;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @org.junit.jupiter.api.BeforeEach
    void enterInstitution() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
    }

    @org.junit.jupiter.api.AfterEach
    void leaveInstitution() {
        com.sleekydz86.core.tenant.TenantContext.clear();
    }

    @BeforeEach
    void prepare() throws IOException {
        when(distributedLockService.tryLock(anyString(), anyLong(), anyLong()))
                .thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        when(idempotencyService.getPreviousResult(anyString(), any())).thenReturn(null);
        when(idempotencyService.checkAndSet(anyString(), anyLong())).thenReturn(false);
        doThrow(new DataAccessResourceFailureException("redis unavailable"))
                .when(idempotencyService).saveResult(anyString(), any(), anyLong());
        when(redisTemplate.opsForValue()).thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        jdbc = new JdbcTemplate(dataSource);
        for (String file : AI_MIGRATIONS) {
            runScript(Files.readString(MIGRATIONS.resolve(file), StandardCharsets.UTF_8));
        }
        for (String table : List.of("ai_control", "ai_budget_usage", "ai_call_record", "ai_job_run",
                "ai_review_item")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    @Test
    @DisplayName("AI 모델이 모두 실패하는 동안에도 접수 진료 처방 수납이 정상으로 끝난다")
    void frontDeskFlowWorksDuringTotalAiOutage() throws Exception {
        // given
        controlGate.upsert(JdbcAiControlGate.GLOBAL, true, "outage drill", 1L);
        controlGate.upsert(JdbcAiControlGate.taskScope(AiTask.HEALTH_PROBE), true, "outage drill", 1L);
        AiGateway gateway = failingGateway();
        AtomicBoolean running = new AtomicBoolean(true);
        ConcurrentLinkedQueue<AiCallOutcome> outcomes = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Throwable> leaked = new ConcurrentLinkedQueue<>();
        ExecutorService aiLoad = Executors.newFixedThreadPool(4);
        for (int i = 0; i < 4; i++) {
            aiLoad.submit(() -> {
                while (running.get()) {
                    try {
                        outcomes.add(gateway.complete(AiPayloads.healthProbe()));
                    } catch (Throwable e) {
                        leaked.add(e);
                    }
                }
            });
        }

        // when
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CheckInEntity checkIn = checkInService.createCheckIn(patient.getPatientNoValue(), doctor.getId(),
                department.getId());
        CheckInEntity completedCheckIn = checkInService.completeCheckIn(checkIn.getCheckInId());
        TreatmentEntity treatment = treatmentService.createTreatment(treatmentRequest(completedCheckIn, doctor,
                department));
        PrescriptionEntity prescription = prescriptionService.registerPrescription(prescriptionRequest(patient,
                doctor, treatment));
        PaymentEntity payment = savePayment(treatment, patient, PaymentStatus.UNPAID, 0L, 10000L,
                LocalDateTime.now());
        PaymentResponse paid = paymentService.completePayment(payment.getPaymentId(), completeRequest());
        running.set(false);
        aiLoad.shutdown();
        assertThat(aiLoad.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        gateway.shutdown();

        // then
        assertThat(completedCheckIn.getCheckInStatus()).isEqualTo(CheckInStatus.COMPLETED);
        assertThat(treatment.getTreatmentId()).isNotNull();
        assertThat(prescription.getPrescriptionId()).isNotNull();
        assertThat(paid.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(leaked).isEmpty();
        assertThat(outcomes).isNotEmpty();
        assertThat(outcomes).noneMatch(AiCallOutcome::succeeded);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_record WHERE status = 'RESERVED'",
                Integer.class)).isZero();
    }

    @Test
    @DisplayName("야간 점검은 실제 표에서 이상 건을 찾고 같은 구간은 한 번만 돌며 원래 자료를 바꾸지 않는다")
    void nightlyQualityCheckFindsIssuesWithoutTouchingSource() {
        // given
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CheckInEntity stuckCheckIn = checkInService.createCheckIn(patient.getPatientNoValue(), doctor.getId(),
                department.getId());
        jdbc.update("UPDATE check_in SET check_in_date = NOW() - INTERVAL 3 DAY WHERE check_in_id = ?",
                stuckCheckIn.getCheckInId());
        PatientEntity secondPatient = savePatient();
        CheckInEntity done = checkInService.completeCheckIn(checkInService.createCheckIn(
                secondPatient.getPatientNoValue(), doctor.getId(), department.getId()).getCheckInId());
        TreatmentEntity treatment = treatmentService.createTreatment(treatmentRequest(done, doctor, department));
        jdbc.update("UPDATE treatments SET treatment_status = 'IN_PROGRESS', treatment_date = NOW() - INTERVAL 2 DAY "
                + "WHERE treatment_id = ?", treatment.getTreatmentId());
        PaymentEntity paidWithRemaining = savePayment(treatment, secondPatient, PaymentStatus.PAID, 5000L, 5000L,
                LocalDateTime.now());
        PatientEntity thirdPatient = savePatient();
        CheckInEntity thirdCheckIn = checkInService.completeCheckIn(checkInService.createCheckIn(
                thirdPatient.getPatientNoValue(), doctor.getId(), department.getId()).getCheckInId());
        TreatmentEntity thirdTreatment = treatmentService.createTreatment(treatmentRequest(thirdCheckIn, doctor,
                department));
        PaymentEntity oldUnpaid = savePayment(thirdTreatment, thirdPatient, PaymentStatus.UNPAID, 0L, 10000L,
                LocalDateTime.now().minusDays(40));
        List<Map<String, Object>> before = checksums();

        // when
        AiJobRunner.Result first = qualityJob.run("2026-12-16");
        AiJobRunner.Result repeated = qualityJob.run("2026-12-16");
        AiJobRunner.Result nextWindow = qualityJob.run("2026-12-17");
        long itemId = jdbc.queryForObject("SELECT item_id FROM ai_review_item WHERE rule_code = "
                + "'PAYMENT_PAID_WITH_REMAINING' AND target_id = ?", Long.class, paidWithRemaining.getPaymentId());
        boolean approved = reviewItemService.decide(itemId, true, 1L, "확인함");
        List<Map<String, Object>> after = checksums();

        // then
        assertThat(first).isEqualTo(AiJobRunner.Result.SUCCEEDED);
        assertThat(repeated).isEqualTo(AiJobRunner.Result.SKIPPED);
        assertThat(nextWindow).isEqualTo(AiJobRunner.Result.SUCCEEDED);
        List<String> found = jdbc.queryForList("SELECT CONCAT(rule_code, ':', target_id) FROM ai_review_item",
                String.class);
        assertThat(found).contains(
                "PAYMENT_PAID_WITH_REMAINING:" + paidWithRemaining.getPaymentId(),
                "PAYMENT_UNPAID_OVER_30_DAYS:" + oldUnpaid.getPaymentId(),
                "CHECK_IN_PENDING_OVER_1_DAY:" + stuckCheckIn.getCheckInId(),
                "TREATMENT_IN_PROGRESS_OVER_1_DAY:" + treatment.getTreatmentId());
        assertThat(found).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT result_count FROM ai_job_run WHERE window_key = '2026-12-17'",
                Integer.class)).isZero();
        assertThat(approved).isTrue();
        assertThat(after).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT payment_status FROM payment WHERE payment_id = ?", String.class,
                paidWithRemaining.getPaymentId())).isEqualTo("PAID");
    }

    @Test
    @DisplayName("월 예약이 성공해도 일 예약이 실패하면 운영과 같은 트랜잭션 관리자에서 월 예약도 함께 되돌아간다")
    void monthReservationRollsBackWhenDayReservationFails() {
        // given
        BigDecimal originalDaily = aiProperties.getBudget().getDailyLimitWon();
        AiBudgetLedger.Reservation first = ledger.reserve("r1", AiTask.HEALTH_PROBE, null, AiProvider.ANTHROPIC,
                new BigDecimal("5"));
        BigDecimal monthBefore = reservedOf(ledger.monthKey());
        aiProperties.getBudget().setDailyLimitWon(new BigDecimal("7"));

        try {
            // when
            AiBudgetLedger.Reservation second = ledger.reserve("r2", AiTask.HEALTH_PROBE, null,
                    AiProvider.ANTHROPIC, new BigDecimal("5"));

            // then
            assertThat(first.granted()).isTrue();
            assertThat(second.blockReason()).isEqualTo(AiBlockReason.BUDGET_EXCEEDED);
            assertThat(reservedOf(ledger.monthKey())).isEqualByComparingTo(monthBefore);
            assertThat(reservedOf(ledger.dayKey())).isEqualByComparingTo(new BigDecimal("5"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_record WHERE status = 'RESERVED'",
                    Integer.class)).isEqualTo(1);
        } finally {
            aiProperties.getBudget().setDailyLimitWon(originalDaily);
        }
    }

    @Test
    @DisplayName("스위치 변경과 감사 기록은 함께 저장되고 감사 기록이 실패하면 스위치도 바뀌지 않는다")
    void controlChangeAndAuditCommitTogether() {
        // given
        AiControlUpdateRequest turnOn = new AiControlUpdateRequest("GLOBAL", true, "시험 켜기");
        adminService.updateControl(7L, turnOn, "127.0.0.1", "test");
        AiControlUpdateRequest turnOff = new AiControlUpdateRequest("GLOBAL", false, "시험 끄기");
        jdbc.execute("RENAME TABLE audit_log TO audit_log_moved");

        try {
            // when
            Throwable failure = org.assertj.core.api.Assertions.catchThrowable(
                    () -> adminService.updateControl(7L, turnOff, "127.0.0.1", "test"));

            // then
            assertThat(failure).isNotNull();
            assertThat(jdbc.queryForObject("SELECT enabled FROM ai_control WHERE scope_key = 'GLOBAL'",
                    Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT reason FROM ai_control WHERE scope_key = 'GLOBAL'",
                    String.class)).isEqualTo("시험 켜기");
        } finally {
            jdbc.execute("RENAME TABLE audit_log_moved TO audit_log");
        }
        adminService.updateControl(7L, turnOff, "127.0.0.1", "test");
        assertThat(jdbc.queryForObject("SELECT enabled FROM ai_control WHERE scope_key = 'GLOBAL'", Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'AI_CONTROL_UPDATE' "
                + "AND user_id = 7", Integer.class)).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("검토 판단과 감사 기록은 함께 저장되고 감사 기록이 실패하면 대기 상태로 남는다")
    void reviewDecisionAndAuditCommitTogether() {
        // given
        PatientEntity patient = savePatient();
        DepartmentEntity department = saveDepartment();
        UserEntity doctor = saveDoctor(department);
        CheckInEntity checkIn = checkInService.completeCheckIn(checkInService.createCheckIn(
                patient.getPatientNoValue(), doctor.getId(), department.getId()).getCheckInId());
        long paymentId = savePayment(treatmentService.createTreatment(treatmentRequest(checkIn, doctor, department)),
                patient, PaymentStatus.UNPAID, 0L, 10000L, LocalDateTime.now()).getPaymentId();
        reviewItemService.record("RULE_X", "PAYMENT", paymentId, "설명", "2026-12-16");
        long itemId = jdbc.queryForObject("SELECT item_id FROM ai_review_item WHERE target_id = ?", Long.class, paymentId);
        AiReviewDecisionRequest approve = new AiReviewDecisionRequest(true, "확인");
        jdbc.execute("RENAME TABLE audit_log TO audit_log_moved");

        try {
            // when
            Throwable failure = org.assertj.core.api.Assertions.catchThrowable(
                    () -> adminService.decideReviewItem(7L, itemId, approve, "127.0.0.1", "test"));

            // then
            assertThat(failure).isNotNull();
            assertThat(jdbc.queryForObject("SELECT status FROM ai_review_item WHERE item_id = ?", String.class,
                    itemId)).isEqualTo("PENDING");
        } finally {
            jdbc.execute("RENAME TABLE audit_log_moved TO audit_log");
        }
        adminService.decideReviewItem(7L, itemId, approve, "127.0.0.1", "test");
        assertThat(jdbc.queryForObject("SELECT status FROM ai_review_item WHERE item_id = ?", String.class, itemId))
                .isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'AI_REVIEW_APPROVE' "
                + "AND entity_id = ?", Integer.class, Long.toString(itemId))).isEqualTo(1);
    }

    private BigDecimal reservedOf(String periodKey) {
        return jdbc.queryForObject("SELECT reserved_won FROM ai_budget_usage WHERE period_key = ?",
                BigDecimal.class, periodKey);
    }

    private AiGateway failingGateway() {
        AiProperties properties = new AiProperties();
        properties.getAnthropic().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getAnthropic().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getOpenai().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getOpenai().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getResilience().setRetryBackoff(Duration.ofMillis(10));
        Map<AiProvider, AiTextClient> clients = new EnumMap<>(AiProvider.class);
        clients.put(AiProvider.ANTHROPIC, failing(AiProvider.ANTHROPIC));
        clients.put(AiProvider.OPENAI, failing(AiProvider.OPENAI));
        return new AiGateway(clients, properties, new AiDataPolicy(new AiPromptMasker()), controlGate, ledger,
                new AiMetrics(new SimpleMeterRegistry()), Clock.systemUTC());
    }

    private static AiTextClient failing(AiProvider provider) {
        return new AiTextClient() {
            @Override
            public AiProvider provider() {
                return provider;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new AiCallException(AiErrorKind.SERVER_ERROR, 503, "overloaded");
            }
        };
    }

    private List<Map<String, Object>> checksums() {
        return jdbc.queryForList("CHECKSUM TABLE payment, check_in, treatments, prescriptions");
    }

    private TreatmentCreateRequest treatmentRequest(CheckInEntity checkIn, UserEntity doctor,
            DepartmentEntity department) {
        TreatmentCreateRequest request = new TreatmentCreateRequest();
        request.setTreatmentType(TreatmentType.OUTPATIENT);
        request.setDoctorId(doctor.getId());
        request.setCheckInId(checkIn.getCheckInId());
        request.setPatientNo(checkIn.getPatientEntity().getPatientNoValue());
        request.setDepartmentId(department.getId());
        return request;
    }

    private PrescriptionCreateRequest prescriptionRequest(PatientEntity patient, UserEntity doctor,
            TreatmentEntity treatment) {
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
        request.setTreatmentId(treatment.getTreatmentId());
        request.setPatientNo(patient.getPatientNoValue());
        request.setPrescriptionDocId(doctor.getId());
        request.setPrescriptionType(PrescriptionType.OUTPATIENT);
        request.setPrescriptionItems(new ArrayList<>(List.of(item)));
        return request;
    }

    private PaymentCompleteRequest completeRequest() {
        PaymentCompleteRequest request = new PaymentCompleteRequest();
        request.setPaymentMethod(PaymentMethod.CARD);
        request.setApprovalNumber("approval");
        request.setCardCompany("test-card");
        return request;
    }

    private PaymentEntity savePayment(TreatmentEntity treatment, PatientEntity patient, PaymentStatus status,
            long current, long remain, LocalDateTime paymentDate) {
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
                .paymentDate(paymentDate)
                .build());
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
                .patientTel(PhoneNumber.of("010-" + String.format("%04d", sequence % 10000) + "-3000"))
                .isForeign(false)
                .build());
    }

    private DepartmentEntity saveDepartment() {
        long sequence = SEQUENCE.getAndIncrement();
        return departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("Q" + sequence)
                .name("department-" + sequence)
                .type(DepartmentType.CLINICAL)
                .build());
    }

    private UserEntity saveDoctor(DepartmentEntity department) {
        long sequence = SEQUENCE.getAndIncrement();
        UserEntity saved = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("aidoc" + sequence))
                .password(Password.fromEncrypted("encoded-password"))
                .name("doctor-" + sequence)
                .gender(Gender.MALE)
                .email(Email.of("aidoc" + sequence + "@example.com"))
                .telNum(PhoneNumber.of("010-4000-" + String.format("%04d", sequence % 10000)))
                .department(department)
                .build());
        InstitutionEntity institution = institutionRepository.findByInstitutionCode("T001")
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode("T001").institutionName("기관T001").build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder()
                .user(saved).institution(institution).isPrimary(true).build());
        return saved;
    }

    private void runScript(String script) {
        StringBuilder statement = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (line.trim().startsWith("--")) {
                continue;
            }
            statement.append(line).append('\n');
            if (line.trim().endsWith(";")) {
                jdbc.execute(statement.toString().trim().replaceAll(";$", ""));
                statement.setLength(0);
            }
        }
    }
}
