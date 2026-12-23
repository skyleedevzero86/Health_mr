package com.sleekydz86.emrclinical;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.type.DepartmentType;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.checkin.service.AssignmentService;
import com.sleekydz86.emrclinical.checkin.service.AvailableDoctorSource;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
@Import(AssignmentReassignMySqlTest.Available.class)
class AssignmentReassignMySqlTest {

    private static final String INSTITUTION = "A001";
    private static final List<Long> AVAILABLE = new CopyOnWriteArrayList<>();
    private static long sequence = 900000L;

    @TestConfiguration
    static class Available {
        @Bean
        AvailableDoctorSource availableDoctorSource() {
            return new AvailableDoctorSource() {
                @Override
                public List<Long> availableDoctorIds(String institution, Long departmentId) {
                    return AVAILABLE;
                }

                @Override
                public boolean isOnDuty(String institution, Long userId) {
                    return AVAILABLE.contains(userId);
                }
            };
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
    }

    @Autowired
    private AssignmentService assignmentService;
    @Autowired
    private CheckInService checkInService;
    @Autowired
    private CheckInRepository checkInRepository;
    @Autowired
    private PatientService patientService;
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
    void enterInstitution() throws Exception {
        try (var connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
        }
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(INSTITUTION));
        TenantContext.setTenantId(INSTITUTION);
        AVAILABLE.clear();
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    private DepartmentEntity department() {
        long id = sequence++;
        return departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("D" + id).name("내과" + id).type(DepartmentType.CLINICAL).build());
    }

    private Long user(RoleType role, DepartmentEntity department) {
        return userIn(INSTITUTION, role, department);
    }

    private Long userIn(String institutionCode, RoleType role, DepartmentEntity department) {
        long id = sequence++;
        UserEntity user = userRepository.saveAndFlush(UserEntity.builder()
                .role(role)
                .accountStatus(AccountStatus.ACTIVE)
                .department(department)
                .loginId(LoginId.of("asg" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(Gender.MALE)
                .email(Email.of("asg" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-4444-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity institution = institutionRepository.findByInstitutionCode(institutionCode)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institutionCode).institutionName("기관" + institutionCode).build()));
        userInstitutionRepository.saveAndFlush(
                UserInstitution.builder().user(user).institution(institution).isPrimary(true).build());
        return user.getId();
    }

    private static void enter(String institutionCode) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institutionCode));
        TenantContext.setTenantId(institutionCode);
    }

    private Long patient() {
        long id = sequence++;
        new JdbcTemplate(dataSource).update("INSERT IGNORE INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        return patientService.registerPatient(PatientRegisterRequest.of("이서준", String.format("900101-1%06d", id),
                "M", LocalDate.of(1990, 1, 1), "patient" + id + "@example.com",
                "010-6666-" + String.format("%04d", id % 10000), "N", null)).getPatientNoValue();
    }

    @Test
    @DisplayName("다른 기관 의사를 담당자로 지정한 접수는 거절되고 접수가 남지 않는다")
    void foreignDoctorCannotBeAssignedAtRegistration() {
        // given
        DepartmentEntity department = department();
        Long foreignDoctor = userIn("B001", RoleType.DOCTOR, department);
        Long patientNo = patient();

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> checkInService.createCheckIn(patientNo, foreignDoctor, department.getId()));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.NotFoundException.class);
        assertThat(checkInRepository.findByPatientNoAndInttCd(patientNo, INSTITUTION)).isEmpty();
    }

    @Test
    @DisplayName("관리자도 다른 기관 의사를 담당자로 지정할 수 없다")
    void administratorCannotAssignForeignDoctor() {
        // given
        DepartmentEntity department = department();
        Long foreignDoctor = userIn("B001", RoleType.DOCTOR, department);
        Long patientNo = patient();
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> checkInService.createCheckIn(patientNo, foreignDoctor, department.getId()));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.NotFoundException.class);
        assertThat(checkInRepository.findByPatientNoAndInttCd(patientNo, INSTITUTION)).isEmpty();
    }

    @Test
    @DisplayName("다른 기관 환자는 접수할 수 없고 접수가 남지 않는다")
    void foreignPatientCannotBeCheckedIn() {
        // given
        DepartmentEntity department = department();
        Long doctor = user(RoleType.DOCTOR, department);
        enter("B001");
        Long foreignPatient = patient();
        enter(INSTITUTION);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> checkInService.createCheckIn(foreignPatient, doctor, department.getId()));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.NotFoundException.class);
        assertThat(checkInRepository.findByPatientNoAndInttCd(foreignPatient, INSTITUTION)).isEmpty();
    }

    @Test
    @DisplayName("같은 기관 의사와 담당자 없는 접수는 그대로 등록된다")
    void sameInstitutionDoctorAndUnassignedAreAccepted() {
        // given
        DepartmentEntity department = department();
        Long doctor = user(RoleType.DOCTOR, department);

        // when
        var assigned = checkInService.createCheckIn(patient(), doctor, department.getId());
        var waiting = checkInService.createCheckIn(patient(), null, department.getId());

        // then
        assertThat(assigned.getUserEntity().getId()).isEqualTo(doctor);
        assertThat(waiting.getUserEntity()).isNull();
    }

    private Long waitingCheckIn(DepartmentEntity department) {
        long id = sequence++;
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT IGNORE INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        var patient = patientService.registerPatient(PatientRegisterRequest.of("김하늘", String.format("900101-1%06d", id),
                "M", LocalDate.of(1990, 1, 1), "patient" + id + "@example.com",
                "010-3333-" + String.format("%04d", id % 10000), "N", null));
        return checkInService.createCheckIn(patient.getPatientNoValue(), null, department.getId()).getCheckInId();
    }

    private Long count(String sql, Long checkInId) {
        return new JdbcTemplate(dataSource).queryForObject(sql, Long.class, checkInId);
    }

    @Test
    @DisplayName("두 간호사가 동시에 다시 배정해도 한 번만 배정된다")
    void concurrentReassignAssignsOnce() throws Exception {
        // given
        DepartmentEntity department = department();
        Long firstNurse = user(RoleType.NURSE, department);
        Long secondNurse = user(RoleType.NURSE, department);
        Long firstDoctor = user(RoleType.DOCTOR, department);
        Long secondDoctor = user(RoleType.DOCTOR, department);
        AVAILABLE.addAll(List.of(firstDoctor, secondDoctor));
        Long checkInId = waitingCheckIn(department);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        var attempts = List.of(List.of(firstNurse, firstDoctor), List.of(secondNurse, secondDoctor));

        // when
        List<Future<Boolean>> results = new ArrayList<>();
        for (List<Long> attempt : attempts) {
            results.add(pool.submit(() -> {
                TenantContext.setTenantIds(List.of(INSTITUTION));
                TenantContext.setTenantId(INSTITUTION);
                try {
                    start.await();
                    assignmentService.reassign(attempt.get(0), checkInId, attempt.get(1), null);
                    return true;
                } catch (RuntimeException refused) {
                    return false;
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        int succeeded = 0;
        for (Future<Boolean> result : results) {
            if (result.get(30, TimeUnit.SECONDS)) {
                succeeded++;
            }
        }
        pool.shutdown();

        // then
        assertThat(succeeded).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM check_in_assignment_history WHERE check_in_id = ? AND action = 'REASSIGNED'",
                checkInId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("거절한 뒤에는 대기로 남고 거절한 의사에게는 다시 배정할 수 없으며 이력이 남는다")
    void rejectionKeepsHistoryAndExcludesRejector() {
        // given
        DepartmentEntity department = department();
        Long nurse = user(RoleType.NURSE, department);
        Long rejector = user(RoleType.DOCTOR, department);
        Long other = user(RoleType.DOCTOR, department);
        AVAILABLE.addAll(List.of(rejector, other));
        Long checkInId = waitingCheckIn(department);
        assignmentService.reassign(nurse, checkInId, rejector, null);

        // when
        assignmentService.reject(rejector, checkInId);

        // then
        assertThat(checkInRepository.findByCheckInIdAndInttCd(checkInId, INSTITUTION).orElseThrow().getUserEntity()).isNull();
        assertThatThrownBy(() -> assignmentService.reassign(nurse, checkInId, rejector, null))
                .hasMessageContaining("거절하지 않은");
        assignmentService.reassign(nurse, checkInId, other, null);
        assertThat(count("SELECT COUNT(*) FROM check_in_assignment_history WHERE check_in_id = ?", checkInId))
                .isEqualTo(4L);
    }

    @Test
    @DisplayName("전날 접수는 배정 대기와 다시 배정한 건만 같은 기관에서 조회된다")
    void carriedOverIncludesWaitingAndReassignedOnly() {
        // given
        DepartmentEntity department = department();
        Long nurse = user(RoleType.NURSE, department);
        Long doctor = user(RoleType.DOCTOR, department);
        AVAILABLE.add(doctor);
        Long waiting = waitingCheckIn(department);
        Long reassigned = waitingCheckIn(department);
        assignmentService.reassign(nurse, reassigned, doctor, null);
        long id = sequence++;
        var patient = patientService.registerPatient(PatientRegisterRequest.of("박지우", String.format("900101-2%06d", id),
                "F", LocalDate.of(1990, 1, 1), "patient" + id + "@example.com",
                "010-5555-" + String.format("%04d", id % 10000), "N", null));
        Long assigned = checkInService.createCheckIn(patient.getPatientNoValue(), doctor, department.getId()).getCheckInId();
        new JdbcTemplate(dataSource).update("UPDATE check_in SET checkin_day = ? WHERE check_in_id IN (?, ?, ?)",
                LocalDate.now().minusDays(1), waiting, reassigned, assigned);

        // when
        List<Long> found = checkInRepository.findCarriedOver(LocalDate.now(), INSTITUTION).stream()
                .map(checkIn -> checkIn.getCheckInId()).toList();
        List<Long> foreign = checkInRepository.findCarriedOver(LocalDate.now(), "Z999").stream()
                .map(checkIn -> checkIn.getCheckInId()).toList();

        // then
        assertThat(found).contains(waiting, reassigned).doesNotContain(assigned);
        assertThat(foreign).doesNotContain(waiting, reassigned, assigned);
    }
}
