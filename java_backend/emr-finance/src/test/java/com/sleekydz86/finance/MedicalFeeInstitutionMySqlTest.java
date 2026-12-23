package com.sleekydz86.finance;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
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
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import com.sleekydz86.finance.medicalfee.entity.MedicalTypeEntity;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.medicalfee.repository.MedicalTypeRepository;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeStatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class MedicalFeeInstitutionMySqlTest {

    private static final String HOME = "F001";
    private static final String OTHER = "F002";
    private static long sequence = 500000L;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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

    @Autowired
    private MedicalFeeService medicalFeeService;
    @Autowired
    private MedicalFeeStatisticsService medicalFeeStatisticsService;
    @Autowired
    private MedicalFeeRepository medicalFeeRepository;
    @Autowired
    private MedicalTypeRepository medicalTypeRepository;
    @Autowired
    private CheckInService checkInService;
    @Autowired
    private TreatmentService treatmentService;
    @Autowired
    private PatientRepository patientRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserInstitutionRepository userInstitutionRepository;
    @Autowired
    private InstitutionRepository institutionRepository;
    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void enterHome() {
        Map<String, Object> stored = new HashMap<>();
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(call -> stored.get(call.<String>getArgument(0)));
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(1)))
                .when(values).set(anyString(), any(), anyLong(), any());
        enter(HOME);
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    private static void enter(String institution) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    private Long user(RoleType role, String institution) {
        long id = sequence++;
        UserEntity user = userRepository.saveAndFlush(UserEntity.builder()
                .role(role)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("fee" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(Gender.MALE)
                .email(Email.of("fee" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-7777-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity found = institutionRepository.findByInstitutionCode(institution)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institution).institutionName("기관" + institution).build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder().user(user).institution(found).isPrimary(true).build());
        return user.getId();
    }

    private Long treatment() {
        long id = sequence++;
        PatientEntity patient = patientRepository.saveAndFlush(PatientEntity.builder()
                .patientNo(PatientNumber.of(id))
                .patientName("박지후")
                .patientRrn(ResidentRegistrationNumber.of("900101-1" + id))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("fee-patient" + id + "@example.com"))
                .patientTel(PhoneNumber.of("010-8888-" + String.format("%04d", id % 10000)))
                .isForeign(false)
                .build());
        DepartmentEntity department = departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("F" + id).name("내과" + id).type(DepartmentType.CLINICAL).build());
        Long doctor = user(RoleType.DOCTOR, TenantContext.getTenantId());
        Long checkIn = checkInService.createCheckIn(patient.getPatientNoValue(), doctor, department.getId()).getCheckInId();
        checkInService.completeCheckIn(checkIn);
        TreatmentCreateRequest request = new TreatmentCreateRequest();
        request.setTreatmentType(TreatmentType.OUTPATIENT);
        request.setDoctorId(doctor);
        request.setCheckInId(checkIn);
        request.setDepartmentId(department.getId());
        return treatmentService.createTreatment(request).getTreatmentId();
    }

    private Long fee(Long treatmentId, long amount) {
        long id = sequence++;
        MedicalTypeEntity type = medicalTypeRepository.saveAndFlush(MedicalTypeEntity.builder()
                .medicalTypeCode("F" + id).medicalTypeName("진찰료" + id).medicalTypeFee(Money.of(amount)).isActive(true).build());
        return medicalFeeRepository.saveAndFlush(MedicalFeeEntity.builder()
                .medicalTypeEntity(type).treatmentEntity(treatmentService.getTreatmentById(treatmentId))
                .medicalFeeAmount(Money.of(amount)).quantity(1).build()).getMedicalFeeId();
    }

    private Long storedAmount(Long feeId) {
        return new JdbcTemplate(dataSource).queryForObject(
                "SELECT medical_fee_amount FROM medical_fee WHERE medical_fee_id = ?", Long.class, feeId);
    }

    @Test
    @DisplayName("우리 기관이 먼저 조회해 둔 진료의 진료비도 다른 기관은 볼 수 없다")
    void cachedFeesAreNotVisibleToOtherInstitution() {
        // given
        Long treatmentId = treatment();
        Long feeId = fee(treatmentId, 12000L);
        medicalFeeService.getMedicalFeesByTreatmentId(treatmentId);

        // when
        enter(OTHER);
        Throwable thrown = catchThrowable(() -> medicalFeeService.getMedicalFeesByTreatmentId(treatmentId));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        enter(HOME);
        assertThat(medicalFeeService.getMedicalFeesByTreatmentId(treatmentId))
                .extracting(MedicalFeeResponse::getMedicalFeeId).containsExactly(feeId);
    }

    @Test
    @DisplayName("다른 기관 진료비는 번호로 상세를 볼 수 없고 우리 기관 것은 볼 수 있다")
    void detailIsLimitedToInstitution() {
        // given
        Long feeId = fee(treatment(), 13000L);
        Long reader = user(RoleType.STAFF, HOME);
        assertThat(medicalFeeService.readMedicalFeeDetail(reader, feeId, null)).isNotNull();

        // when
        enter(OTHER);
        Throwable thrown = catchThrowable(() -> medicalFeeService.readMedicalFeeDetail(reader, feeId, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("진료비 전체 목록과 내보내기에는 우리 기관 것만 나온다")
    void listAndExportAreLimitedToInstitution() {
        // given
        Long home = fee(treatment(), 14000L);
        Long reader = user(RoleType.STAFF, HOME);
        enter(OTHER);
        Long other = fee(treatment(), 15000L);
        Long otherType = medicalFeeService.getMedicalFeesByTreatmentId(
                new JdbcTemplate(dataSource).queryForObject(
                        "SELECT treatment_id FROM medical_fee WHERE medical_fee_id = ?", Long.class, other))
                .get(0).getMedicalTypeId();
        enter(HOME);

        // when
        List<Long> listed = medicalFeeService.readAllMedicalFees(reader, PageRequest.of(0, 500), null)
                .map(MedicalFeeResponse::getMedicalFeeId).getContent();
        List<Long> exported = medicalFeeService.readMedicalFeesForExport(reader, null, null, null, null).stream()
                .map(MedicalFeeEntity::getMedicalFeeId).toList();
        List<Long> exportedByDay = medicalFeeService.readMedicalFeesForExport(reader, LocalDate.now(), LocalDate.now(), null, null)
                .stream().map(MedicalFeeEntity::getMedicalFeeId).toList();
        List<MedicalFeeEntity> exportedByType = medicalFeeService.readMedicalFeesForExport(reader, null, null, otherType, null);

        // then
        assertThat(listed).contains(home).doesNotContain(other);
        assertThat(exported).contains(home).doesNotContain(other);
        assertThat(exportedByDay).contains(home).doesNotContain(other);
        assertThat(exportedByType).isEmpty();
    }

    @Test
    @DisplayName("다른 기관 진료비는 수정이 거절되고 금액이 그대로다")
    void updateIsLimitedToInstitution() {
        // given
        Long feeId = fee(treatment(), 16000L);
        MedicalFeeUpdateRequest request = new MedicalFeeUpdateRequest();
        request.setMedicalFeeAmount(1L);

        // when
        enter(OTHER);
        Throwable thrown = catchThrowable(() -> medicalFeeService.updateMedicalFee(feeId, request));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(storedAmount(feeId)).isEqualTo(16000L);
    }

    @Test
    @DisplayName("일일과 기간 통계에는 다른 기관 진료비가 더해지지 않는다")
    void statisticsAreLimitedToInstitution() {
        // given
        LocalDate today = LocalDate.now();
        long dailyBefore = medicalFeeStatisticsService.getDailyStatistics(today).getTotalAmount();
        long periodBefore = medicalFeeStatisticsService.getPeriodStatistics(today, today).getTotalAmount();
        fee(treatment(), 17000L);
        enter(OTHER);
        fee(treatment(), 900000L);
        enter(HOME);

        // when
        long daily = medicalFeeStatisticsService.getDailyStatistics(today).getTotalAmount();
        long period = medicalFeeStatisticsService.getPeriodStatistics(today, today).getTotalAmount();

        // then
        assertThat(daily - dailyBefore).isEqualTo(17000L);
        assertThat(period - periodBefore).isEqualTo(17000L);
    }
}
