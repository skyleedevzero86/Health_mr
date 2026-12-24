package com.sleekydz86.finance;

import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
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
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.KcdCodeEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.diagnosis.repository.KcdCodeRepository;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import com.sleekydz86.finance.certfee.CertificateFeeEntity;
import com.sleekydz86.finance.certfee.CertificateFeeRepository;
import com.sleekydz86.finance.certfee.CertificateFeeService;
import com.sleekydz86.finance.certfee.CertificateFeeStatus;
import com.sleekydz86.finance.parking.ParkingIncidentRepository;
import com.sleekydz86.finance.parking.ParkingPassEntity;
import com.sleekydz86.finance.parking.ParkingPassRepository;
import com.sleekydz86.finance.parking.ParkingPassService;
import com.sleekydz86.finance.parking.ParkingPassStatus;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class CertificateFeeParkingMySqlConcurrencyTest {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CertificateFeeParkingMySqlConcurrencyTest.class);


    private static final String INSTITUTION = "T001";
    private static final AtomicLong SEQUENCE = new AtomicLong(9300001);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
        registry.add("emr.certificate-fee.diagnosis-amount", () -> "20000");
        registry.add("parking.maintenance.enabled", () -> "false");
    }

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @MockitoBean
    private FinancePermissionPolicy permissionPolicy;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private KcdCodeRepository kcdCodeRepository;

    @Autowired
    private DiagnosisCertificateRepository certificateRepository;

    @Autowired
    private DiagnosisCertificateService certificateService;

    @Autowired
    private CertificateFeeService feeService;

    @Autowired
    private com.sleekydz86.finance.certfee.CertificateFeeConflictMetrics conflictMetrics;

    @Autowired
    private CertificateFeeRepository feeRepository;

    @Autowired
    private ParkingPassService passService;

    @Autowired
    private ParkingPassRepository passRepository;

    @Autowired
    private ParkingIncidentRepository incidentRepository;

    @Autowired
    private AuditRepository auditRepository;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private UserEntity doctor;
    private PatientEntity patient;
    private KcdCodeEntity kcd;
    private String plate;
    private String otherPlate;

    @Autowired
    private javax.sql.DataSource dataSource;

    private static final java.nio.file.Path MIGRATION_DIR = java.nio.file.Path.of("..", "db", "mysql", "migration");

    private void useMigrationSchemaForFinanceTables() throws Exception {
        try (java.sql.Connection connection = dataSource.getConnection();
             java.sql.Statement statement = connection.createStatement()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            boolean migrationSchema;
            try (java.sql.ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = 'certificate_fee' "
                    + "AND table_comment = '제증명 수수료'")) {
                rs.next();
                migrationSchema = rs.getInt(1) > 0;
            }
            if (!migrationSchema) {
                statement.execute("DROP TABLE IF EXISTS parking_exemption_incident");
                statement.execute("DROP TABLE IF EXISTS parking_exemption_pass");
                statement.execute("DROP TABLE IF EXISTS certificate_fee");
                for (String script : List.of("V60__Create_certificate_fee_table.sql",
                        "V61__Create_parking_exemption_pass_table.sql", "V62__Create_parking_exemption_incident_table.sql")) {
                    org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
                            new org.springframework.core.io.FileSystemResource(MIGRATION_DIR.resolve(script)));
                }
            }
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        try (java.sql.Connection connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
        }
        useMigrationSchemaForFinanceTables();
        when(permissionPolicy.canCancelFee(org.mockito.ArgumentMatchers.anyLong())).thenReturn(true);
        enterTenant();
        transactionTemplate = new TransactionTemplate(transactionManager);
        plate = nextPlate();
        otherPlate = nextPlate();
        DepartmentEntity department = departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("D" + SEQUENCE.getAndIncrement()).name("department-" + SEQUENCE.getAndIncrement())
                .type(DepartmentType.CLINICAL).build());
        long sequence = SEQUENCE.getAndIncrement();
        doctor = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR).accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("doctor" + sequence)).password(Password.fromEncrypted("encoded-password"))
                .name("doctor-" + sequence).gender(Gender.MALE).email(Email.of("doctor" + sequence + "@example.com"))
                .telNum(PhoneNumber.of("010-2000-" + String.format("%04d", sequence % 10000)))
                .department(department).build());
        patient = savePatient();
        kcd = kcdCodeRepository.saveAndFlush(KcdCodeEntity.builder()
                .code("K" + (sequence % 100000)).nameKorean("name").build());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static String nextPlate() {
        return "12가" + String.format("%04d", SEQUENCE.getAndIncrement() % 10000);
    }

    private static void enterTenant() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(INSTITUTION));
        TenantContext.setTenantId(INSTITUTION);
    }

    private PatientEntity savePatient() {
        long sequence = SEQUENCE.getAndIncrement();
        return patientRepository.saveAndFlush(PatientEntity.builder()
                .patientNo(PatientNumber.of(sequence)).patientName("patient-" + sequence)
                .patientRrn(ResidentRegistrationNumber.of("900101-" + sequence)).patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1)).patientEmail(Email.of("patient" + sequence + "@example.com"))
                .patientTel(PhoneNumber.of("010-" + String.format("%04d", sequence % 10000) + "-1000"))
                .isForeign(false).build());
    }

    private DiagnosisCertificateEntity saveCertificate() {
        long sequence = SEQUENCE.getAndIncrement();
        DiagnosisCertificateEntity certificate = DiagnosisCertificateEntity.builder()
                .certificateNumber("C" + sequence).patient(patient).doctor(doctor).kcdCode(kcd)
                .diagnosisName("diagnosis").diagnosisDate(LocalDate.now()).issuedAt(LocalDateTime.now()).build();
        certificate.setInttCd(INSTITUTION);
        return certificateRepository.saveAndFlush(certificate);
    }

    private CertificateFeeEntity paidFee(DiagnosisCertificateEntity certificate) {
        CertificateFeeEntity fee = feeService.bill(doctor.getId(), certificate.getCertificateId());
        return feeService.pay(doctor.getId(), fee.getFeeId(), fee.getVersion(), PaymentMethod.CASH, null,
                fee.getBilledAmount());
    }

    private <T> List<Object> race(List<Callable<T>> tasks) throws Exception {
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Object> outcomes = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    enterTenant();
                    try {
                        ready.countDown();
                        start.await();
                        return task.call();
                    } finally {
                        TenantContext.clear();
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<T> future : futures) {
                try {
                    outcomes.add(future.get());
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                }
            }
        }
        return outcomes;
    }

    private long count(List<Object> outcomes, Class<?> type) {
        return outcomes.stream().filter(type::isInstance).count();
    }

    private List<AuditEntity> audits(String entityType, Long entityId, String actionType) {
        return auditRepository.findAll().stream()
                .filter(a -> entityType.equals(a.getEntityType()) && String.valueOf(entityId).equals(a.getEntityId())
                        && actionType.equals(a.getActionType()))
                .toList();
    }

    private List<CertificateFeeEntity> feesOf(Long certificateId) {
        return feeRepository.findAll().stream().filter(f -> certificateId.equals(f.getCertificateId())).toList();
    }

    @Test
    @DisplayName("미납 청구를 취소한 뒤 동시에 재청구하면 하나만 성공하고 유효 청구는 하나이며 취소 기록은 남는다")
    void concurrentRebillAfterCancelCreatesExactlyOneActiveFee() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        CertificateFeeEntity first = feeService.bill(doctor.getId(), certificate.getCertificateId());
        feeService.cancel(doctor.getId(), first.getFeeId(), first.getVersion(), "오청구");

        // when
        List<Object> outcomes = race(List.of(
                () -> feeService.bill(doctor.getId(), certificate.getCertificateId()),
                () -> feeService.bill(doctor.getId(), certificate.getCertificateId())));

        // then
        String described = outcomes.stream().map(o -> o instanceof Throwable t
                ? t.getClass().getName() + ":" + t.getMessage() + " 원인=" + t.getCause() : "성공").toList().toString();
        assertThat(count(outcomes, CertificateFeeEntity.class)).as(described).isEqualTo(1);
        assertThat(count(outcomes, DuplicateException.class)).as(described).isEqualTo(1);
        List<CertificateFeeEntity> fees = feesOf(certificate.getCertificateId());
        assertThat(fees).hasSize(2);
        assertThat(fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.CANCELLED)).hasSize(1);
        assertThat(fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.UNPAID)).hasSize(1);
        assertThat(audits("CertificateFee", first.getFeeId(), "CERT_FEE_CANCEL")).hasSize(1);
        assertThat(audits("CertificateFee", first.getFeeId(), "CERT_FEE_BILL")).hasSize(1);
    }

    @Test
    @DisplayName("수납 완료나 환불 대기 상태의 청구가 있으면 재청구가 막히고 기존 행은 그대로다")
    void rebillIsBlockedForPaidFee() {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        CertificateFeeEntity paid = paidFee(certificate);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> feeService.bill(doctor.getId(), certificate.getCertificateId()));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(feesOf(certificate.getCertificateId())).hasSize(1);
        assertThat(feeRepository.findById(paid.getFeeId()).orElseThrow().getStatus())
                .isEqualTo(CertificateFeeStatus.PAID);
    }

    @Test
    @DisplayName("청구와 진단서 취소가 경합해도 취소된 진단서에 유효한 미납 청구가 남지 않고 감사가 정합하다")
    void billRacingWithCertificateRevokeLeavesNoActiveUnpaidFee() throws Exception {
        for (int round = 0; round < 5; round++) {
            // given
            DiagnosisCertificateEntity certificate = saveCertificate();

            // when
            List<Object> outcomes = race(List.of(
                    () -> feeService.bill(doctor.getId(), certificate.getCertificateId()),
                    () -> {
                        certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
                        return Boolean.TRUE;
                    }));

            // then
            assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof BusinessException)))
                    .isEmpty();
            boolean billSucceeded = outcomes.stream().anyMatch(o -> o instanceof CertificateFeeEntity);
            assertThat(feesOf(certificate.getCertificateId())).hasSize(billSucceeded ? 1 : 0);
            assertThat(certificateRepository.findById(certificate.getCertificateId()).orElseThrow().getStatus())
                    .isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
            List<CertificateFeeEntity> fees = feesOf(certificate.getCertificateId());
            assertThat(fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.UNPAID)).isEmpty();
            for (CertificateFeeEntity fee : fees) {
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_BILL")).hasSize(1);
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_AUTO_CANCEL")).hasSize(1);
            }
        }
    }

    @Test
    @DisplayName("서로 다른 청구를 같은 승인 키로 동시에 수납하면 하나만 수납되고 나머지는 미납으로 남는다")
    void concurrentPaymentWithSameApprovalKeyPaysOnlyOne() throws Exception {
        // given
        CertificateFeeEntity a = feeService.bill(doctor.getId(), saveCertificate().getCertificateId());
        CertificateFeeEntity b = feeService.bill(doctor.getId(), saveCertificate().getCertificateId());

        // when
        List<Object> outcomes = race(List.of(
                () -> feeService.pay(doctor.getId(), a.getFeeId(), a.getVersion(), PaymentMethod.CARD, "AP-7777",
                        a.getBilledAmount()),
                () -> feeService.pay(doctor.getId(), b.getFeeId(), b.getVersion(), PaymentMethod.CARD, "AP-7777",
                        b.getBilledAmount())));

        // then
        assertThat(count(outcomes, CertificateFeeEntity.class)).isEqualTo(1);
        assertThat(count(outcomes, DuplicateException.class)).isEqualTo(1);
        List<CertificateFeeEntity> fees = List.of(
                feeRepository.findById(a.getFeeId()).orElseThrow(), feeRepository.findById(b.getFeeId()).orElseThrow());
        assertThat(fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.PAID)).hasSize(1);
        assertThat(fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.UNPAID)).hasSize(1);
        long payAudits = audits("CertificateFee", a.getFeeId(), "CERT_FEE_PAY").size()
                + audits("CertificateFee", b.getFeeId(), "CERT_FEE_PAY").size();
        assertThat(payAudits).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 청구를 동시에 수납해도 한 번만 수납되고 수납 감사는 한 건이다")
    void concurrentPaymentOfSameFeePaysOnce() throws Exception {
        // given
        CertificateFeeEntity fee = feeService.bill(doctor.getId(), saveCertificate().getCertificateId());

        // when
        List<Object> outcomes = race(List.of(
                () -> feeService.pay(doctor.getId(), fee.getFeeId(), fee.getVersion(), PaymentMethod.CASH, null,
                        fee.getBilledAmount()),
                () -> feeService.pay(doctor.getId(), fee.getFeeId(), fee.getVersion(), PaymentMethod.CASH, null,
                        fee.getBilledAmount())));

        // then
        assertThat(count(outcomes, CertificateFeeEntity.class)).isEqualTo(1);
        assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof DuplicateException)
                && !(o instanceof BusinessException))).isEmpty();
        assertThat(feeRepository.findById(fee.getFeeId()).orElseThrow().getStatus()).isEqualTo(CertificateFeeStatus.PAID);
        assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_PAY")).hasSize(1);
    }

    @Test
    @DisplayName("면제권 사용과 취소가 경합하면 한쪽만 적용되고 최종 상태와 감사가 일치한다")
    void passUseRacingWithCancelAppliesOnlyOne() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        paidFee(certificate);
        ParkingPassEntity pass = passService.issue(doctor.getId(), certificate.getCertificateId(), plate);

        // when
        List<Object> outcomes = race(List.of(
                () -> passService.use(doctor.getId(), pass.getPassId(), pass.getVersion()),
                () -> passService.cancel(doctor.getId(), pass.getPassId(), pass.getVersion(), "취소")));

        // then
        assertThat(count(outcomes, ParkingPassEntity.class)).isEqualTo(1);
        assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof DuplicateException)
                && !(o instanceof BusinessException))).isEmpty();
        ParkingPassEntity finalPass = passRepository.findById(pass.getPassId()).orElseThrow();
        int useAudits = audits("ParkingPass", pass.getPassId(), "PARKING_PASS_USE").size();
        int cancelAudits = audits("ParkingPass", pass.getPassId(), "PARKING_PASS_CANCEL").size();
        assertThat(finalPass.getStatus()).isIn(ParkingPassStatus.USED, ParkingPassStatus.CANCELLED);
        assertThat(useAudits + cancelAudits).isEqualTo(1);
        assertThat(finalPass.getStatus() == ParkingPassStatus.USED ? useAudits : cancelAudits).isEqualTo(1);
    }

    @Test
    @DisplayName("사용 완료된 면제권은 진단서가 취소되어도 바뀌지 않고 이상 기록만 한 번 남는다")
    void revokeAfterUseKeepsUsedPassAndRecordsIncidentOnce() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        paidFee(certificate);
        ParkingPassEntity pass = passService.issue(doctor.getId(), certificate.getCertificateId(), plate);
        passService.use(doctor.getId(), pass.getPassId(), pass.getVersion());

        // when
        certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
        passService.onCertificateRevoked(INSTITUTION, certificate.getCertificateId());

        // then
        assertThat(passRepository.findById(pass.getPassId()).orElseThrow().getStatus()).isEqualTo(ParkingPassStatus.USED);
        assertThat(audits("ParkingPass", pass.getPassId(), "PARKING_PASS_AUTO_CANCEL")).isEmpty();
        assertThat(incidentRepository.findAll().stream().filter(i -> pass.getPassId().equals(i.getPassId()))).hasSize(1);
    }

    @Test
    @DisplayName("같은 진단서에 대한 동시 면제권 발급은 하나만 성공하고 면제권 행과 발급 감사가 한 건이다")
    void concurrentIssueForSameCertificateCreatesOnePass() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        paidFee(certificate);

        // when
        List<Object> outcomes = race(List.of(
                () -> passService.issue(doctor.getId(), certificate.getCertificateId(), plate),
                () -> passService.issue(doctor.getId(), certificate.getCertificateId(), plate)));

        // then
        assertThat(count(outcomes, ParkingPassEntity.class)).isEqualTo(1);
        assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof DuplicateException)
                && !(o instanceof BusinessException))).isEmpty();
        List<ParkingPassEntity> passes = passRepository.findAll().stream()
                .filter(p -> certificate.getCertificateId().equals(p.getCertificateId())).toList();
        assertThat(passes).hasSize(1);
        assertThat(audits("ParkingPass", passes.get(0).getPassId(), "PARKING_PASS_ISSUE")).hasSize(1);
    }

    @Test
    @DisplayName("서로 다른 진단서라도 같은 환자와 같은 날 동시에 발급하면 하나만 성공한다")
    void concurrentIssueForSamePatientSameDayCreatesOnePass() throws Exception {
        // given
        DiagnosisCertificateEntity first = saveCertificate();
        DiagnosisCertificateEntity second = saveCertificate();
        paidFee(first);
        paidFee(second);

        // when
        List<Object> outcomes = race(List.of(
                () -> passService.issue(doctor.getId(), first.getCertificateId(), plate),
                () -> passService.issue(doctor.getId(), second.getCertificateId(), otherPlate)));

        // then
        assertThat(count(outcomes, ParkingPassEntity.class)).isEqualTo(1);
        assertThat(count(outcomes, DuplicateException.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("서로 다른 환자가 같은 차량으로 같은 날 동시에 발급하면 하나만 성공한다")
    void concurrentIssueForSameVehicleCreatesOnePass() throws Exception {
        // given
        DiagnosisCertificateEntity first = saveCertificate();
        patient = savePatient();
        DiagnosisCertificateEntity second = saveCertificate();
        paidFee(first);
        paidFee(second);

        // when
        List<Object> outcomes = race(List.of(
                () -> passService.issue(doctor.getId(), first.getCertificateId(), plate),
                () -> passService.issue(doctor.getId(), second.getCertificateId(), plate)));

        // then
        assertThat(count(outcomes, ParkingPassEntity.class)).isEqualTo(1);
        assertThat(count(outcomes, DuplicateException.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("공유 잠금과 최신 청구 서브쿼리를 함께 쓴 조회가 MySQL에서 실행되고 가장 최근 청구를 돌려준다")
    void sharedLockLatestFeeQueryRunsOnMySql() {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        CertificateFeeEntity first = feeService.bill(doctor.getId(), certificate.getCertificateId());
        feeService.cancel(doctor.getId(), first.getFeeId(), first.getVersion(), "오청구");
        CertificateFeeEntity second = feeService.bill(doctor.getId(), certificate.getCertificateId());

        // when
        CertificateFeeEntity latest = transactionTemplate.execute(status -> feeRepository
                .findByCertificateForShare(INSTITUTION, "DIAGNOSIS", certificate.getCertificateId()).orElseThrow());
        DiagnosisCertificateEntity revokedCertificate = saveCertificate();
        paidFee(revokedCertificate);
        transactionTemplate.executeWithoutResult(status -> certificateRepository
                .findById(revokedCertificate.getCertificateId()).orElseThrow().revoke());
        List<String> institutions = feeRepository.findInstitutionsWithUnflaggedPaid(
                DiagnosisCertificateEntity.CertificateStatus.REVOKED);

        // then
        assertThat(latest.getFeeId()).isEqualTo(second.getFeeId());
        assertThat(institutions).contains(INSTITUTION);
    }

    @Test
    @DisplayName("진단서 표와 수수료 표의 문자 정렬 규칙이 달라도 환불 표시가 필요한 병원을 찾는다")
    void unflaggedPaidInstitutionsAreFoundAcrossCollations() {
        // given
        org.springframework.jdbc.core.JdbcTemplate jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        String column = "ALTER TABLE diagnosis_certificate MODIFY intt_cd VARCHAR(%s) CHARACTER SET utf8mb4 COLLATE %s %s";
        java.util.Map<String, Object> before = jdbc.queryForMap("SELECT CHARACTER_MAXIMUM_LENGTH AS len, COLLATION_NAME AS name, "
                + "IS_NULLABLE AS nullable FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'diagnosis_certificate' AND column_name = 'intt_cd'");
        String nullable = "YES".equals(before.get("nullable")) ? "NULL" : "NOT NULL";
        String feeCollation = jdbc.queryForObject("SELECT COLLATION_NAME FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = 'certificate_fee' AND column_name = 'intt_cd'", String.class);
        String other = "utf8mb4_unicode_ci".equals(feeCollation) ? "utf8mb4_0900_ai_ci" : "utf8mb4_unicode_ci";
        DiagnosisCertificateEntity certificate = saveCertificate();
        paidFee(certificate);
        transactionTemplate.executeWithoutResult(status -> certificateRepository
                .findById(certificate.getCertificateId()).orElseThrow().revoke());
        jdbc.execute(column.formatted(before.get("len"), other, nullable));

        try {
            // when
            List<String> institutions = feeRepository.findInstitutionsWithUnflaggedPaid(
                    DiagnosisCertificateEntity.CertificateStatus.REVOKED);

            // then
            assertThat(institutions).contains(INSTITUTION);
        } finally {
            jdbc.execute(column.formatted(before.get("len"), before.get("name"), nullable));
        }
    }

    @Test
    @DisplayName("진단서 취소 대조는 수납 완료 건에 환불 필요를 한 번만 표시하고 환불 완료로 바꾸지 않으며 감사가 한 건이다")
    void reconcileMarksRefundRequiredOnceWithoutRefunding() {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        CertificateFeeEntity paid = paidFee(certificate);
        transactionTemplate.executeWithoutResult(status -> certificateRepository
                .findById(certificate.getCertificateId()).orElseThrow().revoke());

        // when
        int first = feeService.reconcileRefundRequired(INSTITUTION);
        int second = feeService.reconcileRefundRequired(INSTITUTION);

        // then
        CertificateFeeEntity current = feeRepository.findById(paid.getFeeId()).orElseThrow();
        assertThat(first).isGreaterThanOrEqualTo(1);
        assertThat(second).isZero();
        assertThat(current.getStatus()).isEqualTo(CertificateFeeStatus.PAID);
        assertThat(current.isRefundRequired()).isTrue();
        assertThat(audits("CertificateFee", paid.getFeeId(), "CERT_FEE_AUTO_REFUND_REQUIRED")).hasSize(1);
        AuditEntity refundAudit = audits("CertificateFee", paid.getFeeId(), "CERT_FEE_AUTO_REFUND_REQUIRED").get(0);
        assertThat(refundAudit.getUserId()).isZero();
        assertThat(refundAudit.getAfterData()).contains("SYSTEM").contains("\"from\":\"PAID\"")
                .contains("\"to\":\"PAID\"").contains("진단서 취소 대조").contains(INSTITUTION)
                .contains(String.valueOf(paid.getFeeId()));
        assertThat(feeService.listRefundPending(0, 20).getContent())
                .extracting(CertificateFeeEntity::getFeeId).contains(paid.getFeeId());
    }

    @Test
    @DisplayName("진단서 취소와 수납이 경합해도 교착 없이 끝나고 수납이면 환불 필요 표시 미납이면 자동 취소로 수렴하며 감사가 정합하다")
    void revokeRacingWithPaymentConvergesWithoutDeadlock() throws Exception {
        for (int round = 0; round < 5; round++) {
            // given
            DiagnosisCertificateEntity certificate = saveCertificate();
            CertificateFeeEntity fee = feeService.bill(doctor.getId(), certificate.getCertificateId());

            // when
            List<Object> outcomes = race(List.of(
                    () -> feeService.pay(doctor.getId(), fee.getFeeId(), fee.getVersion(), PaymentMethod.CASH, null,
                            fee.getBilledAmount()),
                    () -> {
                        certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
                        return Boolean.TRUE;
                    }));
            feeService.reconcileRefundRequired(INSTITUTION);

            // then
            assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof BusinessException)
                    && !(o instanceof DuplicateException))).isEmpty();
            CertificateFeeEntity current = feeRepository.findById(fee.getFeeId()).orElseThrow();
            assertThat(current.getStatus()).isIn(CertificateFeeStatus.PAID, CertificateFeeStatus.CANCELLED);
            if (current.getStatus() == CertificateFeeStatus.PAID) {
                assertThat(current.isRefundRequired()).isTrue();
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_PAY")).hasSize(1);
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_AUTO_REFUND_REQUIRED")).hasSize(1);
            } else {
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_AUTO_CANCEL")).hasSize(1);
                assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_PAY")).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("진단서 취소와 수수료 취소가 경합해도 교착 없이 끝나고 취소 감사는 한쪽 처리자로 한 건이다")
    void revokeRacingWithFeeCancelEndsCancelledWithOneAudit() throws Exception {
        for (int round = 0; round < 5; round++) {
            // given
            DiagnosisCertificateEntity certificate = saveCertificate();
            CertificateFeeEntity fee = feeService.bill(doctor.getId(), certificate.getCertificateId());

            // when
            List<Object> outcomes = race(List.of(
                    () -> feeService.cancel(doctor.getId(), fee.getFeeId(), fee.getVersion(), "오청구"),
                    () -> {
                        certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
                        return Boolean.TRUE;
                    }));

            // then
            assertThat(outcomes.stream().filter(o -> o instanceof Throwable && !(o instanceof BusinessException)
                    && !(o instanceof DuplicateException))).isEmpty();
            assertThat(feeRepository.findById(fee.getFeeId()).orElseThrow().getStatus())
                    .isEqualTo(CertificateFeeStatus.CANCELLED);
            int cancelAudits = audits("CertificateFee", fee.getFeeId(), "CERT_FEE_CANCEL").size();
            int autoCancelAudits = audits("CertificateFee", fee.getFeeId(), "CERT_FEE_AUTO_CANCEL").size();
            assertThat(cancelAudits + autoCancelAudits).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("같은 진단서를 동시에 취소해도 모두 성공하고 이벤트 결과는 한 번만 반영되어 자동 취소 감사가 한 건이다")
    void concurrentRevokeOfSameCertificateIsIdempotent() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        CertificateFeeEntity fee = feeService.bill(doctor.getId(), certificate.getCertificateId());

        // when
        List<Object> outcomes = race(List.of(
                () -> {
                    certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
                    return Boolean.TRUE;
                },
                () -> {
                    certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");
                    return Boolean.TRUE;
                }));
        certificateService.revoke(1L, certificate.getCertificateId(), "발급 오류");

        // then
        assertThat(outcomes).allMatch(o -> Boolean.TRUE.equals(o));
        assertThat(certificateRepository.findById(certificate.getCertificateId()).orElseThrow().getStatus())
                .isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
        assertThat(feeRepository.findById(fee.getFeeId()).orElseThrow().getStatus())
                .isEqualTo(CertificateFeeStatus.CANCELLED);
        assertThat(audits("CertificateFee", fee.getFeeId(), "CERT_FEE_AUTO_CANCEL")).hasSize(1);
    }

    @Test
    @DisplayName("사용 갱신 쿼리는 버전이 다르거나 발급 상태가 아니거나 유효기간이 지나면 한 행도 바꾸지 않는다")
    void markUsedUpdateIsGuardedByVersionStatusAndExpiry() {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        paidFee(certificate);
        ParkingPassEntity pass = passService.issue(doctor.getId(), certificate.getCertificateId(), plate);
        Long passId = pass.getPassId();
        LocalDateTime now = LocalDateTime.now();

        // when
        int wrongVersion = transactionTemplate.execute(status ->
                passRepository.markUsed(passId, INSTITUTION, pass.getVersion() + 1, doctor.getId(), now));
        int expired = transactionTemplate.execute(status ->
                passRepository.markUsed(passId, INSTITUTION, pass.getVersion(), doctor.getId(), pass.getValidUntil().plusSeconds(1)));
        int firstUse = transactionTemplate.execute(status ->
                passRepository.markUsed(passId, INSTITUTION, pass.getVersion(), doctor.getId(), now));
        int secondUseSameVersion = transactionTemplate.execute(status ->
                passRepository.markUsed(passId, INSTITUTION, pass.getVersion(), doctor.getId(), now));
        int cancelAfterUse = transactionTemplate.execute(status ->
                passRepository.cancel(passId, INSTITUTION, pass.getVersion() + 1, doctor.getId(), now, "취소"));

        // then
        assertThat(wrongVersion).isZero();
        assertThat(expired).isZero();
        assertThat(firstUse).isEqualTo(1);
        assertThat(secondUseSameVersion).isZero();
        assertThat(cancelAfterUse).isZero();
        assertThat(passRepository.findById(passId).orElseThrow().getStatus()).isEqualTo(ParkingPassStatus.USED);
    }

    private static int stressRounds() {
        String value = System.getenv("HM_STRESS_ROUNDS");
        return value == null || value.isBlank() ? 40 : Integer.parseInt(value.trim());
    }

    private long serverMetric(String name) throws Exception {
        try (java.sql.Connection connection = dataSource.getConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement(
                     "SELECT `COUNT` FROM information_schema.INNODB_METRICS WHERE NAME = ? AND STATUS = 'enabled'")) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            statement.setString(1, name);
            try (java.sql.ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("서버 지표를 읽지 못했다: " + name);
                }
                return rs.getLong(1);
            }
        }
    }

    private long serverDeadlocks() throws Exception {
        return serverMetric("lock_deadlocks");
    }

    private long serverLockTimeouts() throws Exception {
        return serverMetric("lock_timeouts");
    }

    private <T> List<Object> timedRace(String scenario, int round, List<Callable<T>> tasks) throws Exception {
        long[] elapsed = new long[tasks.size()];
        List<Callable<T>> wrapped = new ArrayList<>();
        for (int index = 0; index < tasks.size(); index++) {
            int slot = index;
            Callable<T> task = tasks.get(index);
            wrapped.add(() -> {
                long begin = System.nanoTime();
                try {
                    return task.call();
                } finally {
                    elapsed[slot] = System.nanoTime() - begin;
                }
            });
        }
        long begin = System.nanoTime();
        List<Object> outcomes = race(wrapped);
        long wall = System.nanoTime() - begin;
        for (int index = 0; index < outcomes.size(); index++) {
            Object outcome = outcomes.get(index);
            String kind = !(outcome instanceof Throwable error) ? "성공"
                    : error instanceof DuplicateException duplicate
                    && duplicate.getCause() instanceof org.springframework.dao.PessimisticLockingFailureException
                    ? "충돌409 교착 변환"
                    : error instanceof DuplicateException ? "충돌409"
                    : error instanceof BusinessException ? "업무 오류"
                    : "서버 오류 " + error.getClass().getSimpleName();
            log.info("경합 표본 시나리오 {} 회차 {} 호출 {} 소요 {}밀리초 결과 {}",
                    scenario, round, index, String.format("%.3f", elapsed[index] / 1_000_000.0), kind);
        }
        log.info("경합 회차 시나리오 {} 회차 {} 전체 소요 {}밀리초", scenario, round, String.format("%.3f", wall / 1_000_000.0));
        return outcomes;
    }

    private static String describe(List<Object> outcomes) {
        return outcomes.stream().map(o -> o instanceof Throwable t
                ? t.getClass().getName() + ":" + t.getMessage() + " cause=" + t.getCause() : "ok").toList().toString();
    }

    @Test
    @DisplayName("재청구 경합을 반복해도 매번 하나만 성공하고 패자는 409이며 행과 청구 감사가 정확히 두 건씩이다 교착 건수는 보고용이다")
    void repeatedRebillRaceAlwaysEndsWithOneWinner() throws Exception {
        // given
        int rounds = stressRounds();
        long deadlocksBefore = serverDeadlocks();
        long timeoutsBefore = serverLockTimeouts();
        List<String> anomalies = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            DiagnosisCertificateEntity certificate = saveCertificate();
            long singleBegin = System.nanoTime();
            CertificateFeeEntity first = feeService.bill(doctor.getId(), certificate.getCertificateId());
            log.info("경합 표본 시나리오 단건 재청구 회차 {} 호출 0 소요 {}밀리초 결과 성공",
                    round, String.format("%.3f", (System.nanoTime() - singleBegin) / 1_000_000.0));
            feeService.cancel(doctor.getId(), first.getFeeId(), first.getVersion(), "오청구");
            List<Object> outcomes = timedRace("rebill", round, List.of(
                    () -> feeService.bill(doctor.getId(), certificate.getCertificateId()),
                    () -> feeService.bill(doctor.getId(), certificate.getCertificateId())));
            List<CertificateFeeEntity> fees = feesOf(certificate.getCertificateId());
            long unpaid = fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.UNPAID).count();
            long cancelled = fees.stream().filter(f -> f.getStatus() == CertificateFeeStatus.CANCELLED).count();
            long billAudits = fees.stream().mapToLong(f -> audits("CertificateFee", f.getFeeId(), "CERT_FEE_BILL").size()).sum();
            if (!(count(outcomes, CertificateFeeEntity.class) == 1 && count(outcomes, DuplicateException.class) == 1
                    && unpaid == 1 && cancelled == 1 && fees.size() == 2 && billAudits == 2)) {
                anomalies.add("회차 " + round + " 청구 건수 " + fees.size() + " 미납 " + unpaid + " 청구 감사 " + billAudits
                        + " " + describe(outcomes));
            }
        }
        log.info("경합 요약 시나리오 재청구 회차 수 {} 이상 건수 {} 서버 교착 증가 {} 서버 잠금 대기 초과 증가 {}",
                rounds, anomalies.size(), serverDeadlocks() - deadlocksBefore, serverLockTimeouts() - timeoutsBefore);

        // then
        assertThat(anomalies).isEmpty();
    }

    @Test
    @DisplayName("같은 진단서 동시 발급을 반복해도 매번 하나만 성공하고 서버 오류가 없다")
    void repeatedIssueSameCertificateRace() throws Exception {
        // given
        int rounds = stressRounds();
        long deadlocksBefore = serverDeadlocks();
        long timeoutsBefore = serverLockTimeouts();
        List<String> anomalies = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            patient = savePatient();
            DiagnosisCertificateEntity certificate = saveCertificate();
            paidFee(certificate);
            String roundPlate = nextPlate();
            List<Object> outcomes = timedRace("issue_same_certificate", round, List.of(
                    () -> passService.issue(doctor.getId(), certificate.getCertificateId(), roundPlate),
                    () -> passService.issue(doctor.getId(), certificate.getCertificateId(), roundPlate)));
            long passes = passRepository.findAll().stream()
                    .filter(p -> certificate.getCertificateId().equals(p.getCertificateId())).count();
            boolean unexpected = outcomes.stream().anyMatch(o -> o instanceof Throwable
                    && !(o instanceof DuplicateException) && !(o instanceof BusinessException));
            if (count(outcomes, ParkingPassEntity.class) != 1 || passes != 1 || unexpected) {
                anomalies.add("회차 " + round + " 면제권 건수 " + passes + " " + describe(outcomes));
            }
        }
        log.info("경합 요약 시나리오 같은 진단서 면제권 발급 회차 수 {} 이상 건수 {} 서버 교착 증가 {} 서버 잠금 대기 초과 증가 {}",
                rounds, anomalies.size(), serverDeadlocks() - deadlocksBefore, serverLockTimeouts() - timeoutsBefore);

        // then
        assertThat(anomalies).isEmpty();
    }

    @Test
    @DisplayName("같은 환자 같은 날 다른 진단서 동시 발급을 반복해도 매번 하나만 성공하고 서버 오류가 없다")
    void repeatedIssueSamePatientRace() throws Exception {
        // given
        int rounds = stressRounds();
        long deadlocksBefore = serverDeadlocks();
        long timeoutsBefore = serverLockTimeouts();
        List<String> anomalies = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            patient = savePatient();
            DiagnosisCertificateEntity first = saveCertificate();
            DiagnosisCertificateEntity second = saveCertificate();
            paidFee(first);
            paidFee(second);
            String firstPlate = nextPlate();
            String secondPlate = nextPlate();
            List<Object> outcomes = timedRace("issue_same_patient", round, List.of(
                    () -> passService.issue(doctor.getId(), first.getCertificateId(), firstPlate),
                    () -> passService.issue(doctor.getId(), second.getCertificateId(), secondPlate)));
            boolean unexpected = outcomes.stream().anyMatch(o -> o instanceof Throwable
                    && !(o instanceof DuplicateException) && !(o instanceof BusinessException));
            if (count(outcomes, ParkingPassEntity.class) != 1 || count(outcomes, DuplicateException.class) != 1 || unexpected) {
                anomalies.add("회차 " + round + " " + describe(outcomes));
            }
        }
        log.info("경합 요약 시나리오 같은 환자 면제권 발급 회차 수 {} 이상 건수 {} 서버 교착 증가 {} 서버 잠금 대기 초과 증가 {}",
                rounds, anomalies.size(), serverDeadlocks() - deadlocksBefore, serverLockTimeouts() - timeoutsBefore);

        // then
        assertThat(anomalies).isEmpty();
    }

    @Test
    @DisplayName("다른 환자가 같은 차량으로 같은 날 동시 발급을 반복해도 매번 하나만 성공하고 서버 오류가 없다")
    void repeatedIssueSameVehicleRace() throws Exception {
        // given
        int rounds = stressRounds();
        long deadlocksBefore = serverDeadlocks();
        long timeoutsBefore = serverLockTimeouts();
        List<String> anomalies = new ArrayList<>();

        // when
        for (int round = 0; round < rounds; round++) {
            patient = savePatient();
            DiagnosisCertificateEntity first = saveCertificate();
            patient = savePatient();
            DiagnosisCertificateEntity second = saveCertificate();
            paidFee(first);
            paidFee(second);
            String sharedPlate = nextPlate();
            List<Object> outcomes = timedRace("issue_same_vehicle", round, List.of(
                    () -> passService.issue(doctor.getId(), first.getCertificateId(), sharedPlate),
                    () -> passService.issue(doctor.getId(), second.getCertificateId(), sharedPlate)));
            boolean unexpected = outcomes.stream().anyMatch(o -> o instanceof Throwable
                    && !(o instanceof DuplicateException) && !(o instanceof BusinessException));
            if (count(outcomes, ParkingPassEntity.class) != 1 || count(outcomes, DuplicateException.class) != 1 || unexpected) {
                anomalies.add("회차 " + round + " " + describe(outcomes));
            }
        }
        log.info("경합 요약 시나리오 같은 차량 면제권 발급 회차 수 {} 이상 건수 {} 서버 교착 증가 {} 서버 잠금 대기 초과 증가 {}",
                rounds, anomalies.size(), serverDeadlocks() - deadlocksBefore, serverLockTimeouts() - timeoutsBefore);

        // then
        assertThat(anomalies).isEmpty();
    }

    @Test
    @DisplayName("한 진단서의 수수료 행을 쓰기 잠금으로 잡아도 다른 진단서의 수수료 조회와 잠금은 기다리지 않는다")
    void feeWriteLockOnOneCertificateDoesNotBlockAnotherCertificate() throws Exception {
        // given
        DiagnosisCertificateEntity first = saveCertificate();
        DiagnosisCertificateEntity second = saveCertificate();
        feeService.bill(doctor.getId(), first.getCertificateId());
        feeService.bill(doctor.getId(), second.getCertificateId());
        java.util.concurrent.CountDownLatch firstHolds = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        long[] waitedMillis = new long[1];

        // when
        List<Object> outcomes = race(List.of(
                () -> transactionTemplate.execute(status -> {
                    lockFee(first);
                    firstHolds.countDown();
                    try {
                        release.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "holder";
                }),
                () -> {
                    firstHolds.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    long begin = System.nanoTime();
                    String result = transactionTemplate.execute(status -> {
                        lockFee(second);
                        return "other";
                    });
                    waitedMillis[0] = (System.nanoTime() - begin) / 1_000_000;
                    release.countDown();
                    return result;
                }));

        // then
        log.info("참고 다른 진단서 잠금 대기 {}밀리초 결과 {}", waitedMillis[0], describe(outcomes));
        assertThat(outcomes).as(describe(outcomes)).containsExactlyInAnyOrder("holder", "other");
        assertThat(waitedMillis[0]).isLessThan(2000);
    }

    @Test
    @DisplayName("서로 반대 순서로 행을 잠그면 MySQL 이 실제 교착을 내고 스프링 번역기가 비관적 잠금 실패 예외로 바꾼다")
    void oppositeLockOrderProducesRealDeadlockMappedToPessimisticLockingFailure() throws Exception {
        // given
        DiagnosisCertificateEntity first = saveCertificate();
        DiagnosisCertificateEntity second = saveCertificate();
        long firstFeeId = feeService.bill(doctor.getId(), first.getCertificateId()).getFeeId();
        long secondFeeId = feeService.bill(doctor.getId(), second.getCertificateId()).getFeeId();
        java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
        org.springframework.jdbc.support.SQLExceptionTranslator translator =
                new org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator(dataSource);
        long deadlocksBefore = serverDeadlocks();

        // when
        List<Object> outcomes = race(List.of(
                () -> lockTwoRowsInOrder(firstFeeId, secondFeeId, barrier, translator),
                () -> lockTwoRowsInOrder(secondFeeId, firstFeeId, barrier, translator)));

        // then
        long mapped = outcomes.stream().filter(org.springframework.dao.PessimisticLockingFailureException.class::isInstance).count();
        assertThat(mapped).as(describe(outcomes)).isEqualTo(1);
        assertThat(outcomes.stream().filter(String.class::isInstance).count()).as(describe(outcomes)).isEqualTo(1);
        assertThat(serverDeadlocks() - deadlocksBefore).isEqualTo(1);
    }

    private String lockTwoRowsInOrder(long firstId, long secondId, java.util.concurrent.CyclicBarrier barrier,
                                      org.springframework.jdbc.support.SQLExceptionTranslator translator) throws Exception {
        try (java.sql.Connection connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            connection.setAutoCommit(false);
            try {
                lockRow(connection, firstId);
                barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                lockRow(connection, secondId);
                connection.commit();
                return "locked-both";
            } catch (java.sql.SQLException e) {
                connection.rollback();
                throw translator.translate("deterministic deadlock", "SELECT FOR UPDATE", e);
            }
        }
    }

    private static void lockRow(java.sql.Connection connection, long feeId) throws java.sql.SQLException {
        try (java.sql.PreparedStatement statement = connection.prepareStatement(
                "SELECT fee_id FROM certificate_fee WHERE fee_id = ? FOR UPDATE")) {
            statement.setLong(1, feeId);
            try (java.sql.ResultSet rs = statement.executeQuery()) {
                rs.next();
            }
        }
    }

    @Test
    @DisplayName("진단서 잠금 읽기에서 대기 초과가 나면 청구와 감사는 남지 않고 원인을 보존한 409 가 되며 대기 초과로 센다")
    void certificateReadLockWaitTimeoutLeavesNoFeeAndBecomesConflict() throws Exception {
        // given
        DiagnosisCertificateEntity certificate = saveCertificate();
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService holder = java.util.concurrent.Executors.newSingleThreadExecutor();
        long timeoutsBefore = serverLockTimeouts();
        double countedBefore = conflictMetrics.count("lock_wait_timeout", "read");
        Throwable thrown;
        try {
            java.util.concurrent.Future<String> holding = holder.submit(() -> {
                enterTenant();
                try {
                    return transactionTemplate.execute(status -> {
                        certificateRepository.findByIdAndInttCdForUpdate(certificate.getCertificateId(), INSTITUTION)
                                .orElseThrow();
                        held.countDown();
                        awaitRelease(release);
                        return "held";
                    });
                } finally {
                    TenantContext.clear();
                }
            });
            assertThat(held.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            org.springframework.jdbc.core.JdbcTemplate jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);

            // when
            thrown = org.assertj.core.api.Assertions.catchThrowable(() -> transactionTemplate.execute(status -> {
                jdbc.execute("SET SESSION innodb_lock_wait_timeout = 2");
                try {
                    return feeService.bill(doctor.getId(), certificate.getCertificateId());
                } finally {
                    jdbc.execute("SET SESSION innodb_lock_wait_timeout = 50");
                }
            }));
            release.countDown();
            assertThat(holding.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo("held");
        } finally {
            release.countDown();
            holder.shutdownNow();
        }

        // then
        java.sql.SQLException rootSql = null;
        for (Throwable cause = thrown; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql) {
                rootSql = sql;
            }
        }
        log.info("참고 읽기 단계 잠금 대기 초과 데이터베이스 오류 번호 {} 상태 코드 {}",
                rootSql == null ? "없음" : rootSql.getErrorCode(), rootSql == null ? "없음" : rootSql.getSQLState());
        log.info("참고 읽기 단계 잠금 대기 초과 발생 예외 {} 서버 잠금 대기 초과 증가 {}",
                thrown.getClass().getName(), serverLockTimeouts() - timeoutsBefore);
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(thrown.getCause()).isInstanceOf(org.springframework.dao.PessimisticLockingFailureException.class);
        assertThat(com.sleekydz86.finance.certfee.LockFailureKind.of(thrown))
                .isEqualTo(com.sleekydz86.finance.certfee.LockFailureKind.LOCK_WAIT_TIMEOUT);
        assertThat(conflictMetrics.count("lock_wait_timeout", "read") - countedBefore).isEqualTo(1.0);
        assertThat(conflictMetrics.count("deadlock", "read")).isZero();
        assertThat(feesOf(certificate.getCertificateId())).isEmpty();
        assertThat(auditRepository.findAll().stream().filter(a -> "CERT_FEE_BILL".equals(a.getActionType())
                && a.getAfterData() != null && a.getAfterData().contains(certificate.getCertificateNumber()))).isEmpty();
        org.springframework.http.ResponseEntity<?> response = new com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler()
                .handleBaseException((com.sleekydz86.core.common.exception.custom.BaseException) thrown,
                        new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/test"));
        assertThat(response.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    @DisplayName("JPA 경로에서 서로 반대 순서로 수수료 행을 잠그면 실제 교착이 나고 오류 코드 기준으로 교착으로 분류된다")
    void jpaOppositeOrderDeadlockIsClassifiedAsDeadlock() throws Exception {
        // given
        DiagnosisCertificateEntity first = saveCertificate();
        DiagnosisCertificateEntity second = saveCertificate();
        feeService.bill(doctor.getId(), first.getCertificateId());
        feeService.bill(doctor.getId(), second.getCertificateId());
        java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
        long deadlocksBefore = serverDeadlocks();

        // when
        List<Object> outcomes = race(List.of(
                () -> transactionTemplate.execute(status -> {
                    lockFee(first);
                    awaitBoth(barrier);
                    lockFee(second);
                    return "first-order";
                }),
                () -> transactionTemplate.execute(status -> {
                    lockFee(second);
                    awaitBoth(barrier);
                    lockFee(first);
                    return "second-order";
                })));

        // then
        List<Object> failures = outcomes.stream().filter(o -> !(o instanceof String)).toList();
        assertThat(failures).as(describe(outcomes)).hasSize(1);
        assertThat(failures.get(0)).isInstanceOf(org.springframework.dao.PessimisticLockingFailureException.class);
        java.sql.SQLException deadlockSql = null;
        for (Throwable cause = (Throwable) failures.get(0); cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql) {
                deadlockSql = sql;
            }
        }
        log.info("참고 교착 데이터베이스 오류 번호 {} 상태 코드 {}",
                deadlockSql == null ? "없음" : deadlockSql.getErrorCode(), deadlockSql == null ? "없음" : deadlockSql.getSQLState());
        assertThat(com.sleekydz86.finance.certfee.LockFailureKind.of((Throwable) failures.get(0)))
                .isEqualTo(com.sleekydz86.finance.certfee.LockFailureKind.DEADLOCK);
        assertThat(serverDeadlocks() - deadlocksBefore).isEqualTo(1);
    }

    private static void awaitBoth(java.util.concurrent.CyclicBarrier barrier) {
        try {
            barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitRelease(java.util.concurrent.CountDownLatch release) {
        try {
            release.await(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void lockFee(DiagnosisCertificateEntity certificate) {
        feeRepository.findByCertificateForUpdate(INSTITUTION, "DIAGNOSIS", certificate.getCertificateId()).orElseThrow();
    }
}
