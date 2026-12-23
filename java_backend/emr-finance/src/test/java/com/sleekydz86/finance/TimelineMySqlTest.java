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
import com.sleekydz86.finance.timeline.TimelinePage;
import com.sleekydz86.finance.timeline.TimelineService;
import com.sleekydz86.finance.timeline.TimelineType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class TimelineMySqlTest {

    private static final String HOME = "L001";
    private static final String OTHER = "L002";
    private static long sequence = 600000L;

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
    private TimelineService timelineService;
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
    void enterHome() {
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
                .loginId(LoginId.of("line" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(Gender.MALE)
                .email(Email.of("line" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-7777-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity found = institutionRepository.findByInstitutionCode(institution)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institution).institutionName("기관" + institution).build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder().user(user).institution(found).isPrimary(true).build());
        return user.getId();
    }

    private Long patientWithTreatment() {
        long id = sequence++;
        PatientEntity patient = patientRepository.saveAndFlush(PatientEntity.builder()
                .patientNo(PatientNumber.of(id))
                .patientName("이력환자")
                .patientRrn(ResidentRegistrationNumber.of("900101-1" + id))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("line-patient" + id + "@example.com"))
                .patientTel(PhoneNumber.of("010-8888-" + String.format("%04d", id % 10000)))
                .isForeign(false)
                .build());
        DepartmentEntity department = departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("L" + id).name("내과" + id).type(DepartmentType.CLINICAL).build());
        Long doctor = user(RoleType.DOCTOR, TenantContext.getTenantId());
        Long checkIn = checkInService.createCheckIn(patient.getPatientNoValue(), doctor, department.getId()).getCheckInId();
        checkInService.completeCheckIn(checkIn);
        TreatmentCreateRequest request = new TreatmentCreateRequest();
        request.setTreatmentType(TreatmentType.OUTPATIENT);
        request.setDoctorId(doctor);
        request.setCheckInId(checkIn);
        request.setDepartmentId(department.getId());
        treatmentService.createTreatment(request);
        return patient.getPatientNoValue();
    }

    private long audits(Long userId, Long patientNo) {
        Long count = new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE user_id = ? AND action_type = 'READ' "
                        + "AND entity_type = 'PatientTimeline' AND entity_id = ?",
                Long.class, userId, "patient:" + patientNo);
        return count == null ? 0 : count;
    }

    @Test
    @DisplayName("의무기록은 실제 MySQL에서 진료 이력만 보고 접수는 보지 못하며 조회 감사가 한 줄 남는다")
    void medicalRecordsReadsAllowedEventsAndLeavesAudit() {
        // given
        Long patientNo = patientWithTreatment();
        Long reader = user(RoleType.MEDICAL_RECORDS, HOME);

        // when
        TimelinePage page = timelineService.getTimeline(reader, patientNo, null, null, null, 0, 20);

        // then
        assertThat(page.items()).isNotEmpty().allMatch(event -> event.type() == TimelineType.TREATMENT);
        assertThat(page.allowedTypes())
                .isEqualTo(EnumSet.of(TimelineType.TREATMENT, TimelineType.PRESCRIPTION, TimelineType.CERTIFICATE));
        assertThat(audits(reader, patientNo)).isEqualTo(1L);
    }

    @Test
    @DisplayName("약사는 처방만 볼 수 있어 접수와 진료가 있어도 나오지 않고 요청해도 나오지 않는다")
    void pharmacistCannotSeeCheckInOrTreatment() {
        // given
        Long patientNo = patientWithTreatment();
        Long reader = user(RoleType.PHARMACIST, HOME);

        // when
        TimelinePage all = timelineService.getTimeline(reader, patientNo, null, null, null, 0, 20);
        TimelinePage forced = timelineService.getTimeline(reader, patientNo, null, null,
                EnumSet.of(TimelineType.TREATMENT, TimelineType.PAYMENT), 0, 20);

        // then
        assertThat(all.items()).isEmpty();
        assertThat(forced.items()).isEmpty();
        assertThat(all.allowedTypes()).isEqualTo(EnumSet.of(TimelineType.PRESCRIPTION));
    }

    @Test
    @DisplayName("다른 기관 환자의 타임라인은 약사와 의무기록 모두 찾을 수 없고 감사도 남지 않는다")
    void foreignPatientIsNotFound() {
        // given
        enter(OTHER);
        Long foreignPatient = patientWithTreatment();
        enter(HOME);

        for (RoleType role : List.of(RoleType.PHARMACIST, RoleType.MEDICAL_RECORDS)) {
            Long reader = user(role, HOME);

            // when
            Throwable thrown = catchThrowable(
                    () -> timelineService.getTimeline(reader, foreignPatient, null, null, null, 0, 20));

            // then
            assertThat(thrown).isInstanceOf(NotFoundException.class);
            assertThat(audits(reader, foreignPatient)).isZero();
        }
    }
}
