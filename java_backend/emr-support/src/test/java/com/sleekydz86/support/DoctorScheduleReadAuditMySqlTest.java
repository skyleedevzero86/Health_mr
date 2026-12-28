package com.sleekydz86.support;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentResponse;
import com.sleekydz86.support.doctortreatment.entity.DoctorTreatmentEntity;
import com.sleekydz86.support.doctortreatment.repository.DoctorTreatmentRepository;
import com.sleekydz86.support.doctortreatment.service.DoctorTreatmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class DoctorScheduleReadAuditMySqlTest {

    private static final String HOME = "T001";
    private static final String OTHER = "T002";
    private static final Long READER = 9L;
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 9, 0);
    private static int sequence = 8100;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.properties.hibernate.globally_quoted_identifiers", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired
    private DoctorTreatmentService scheduleService;
    @Autowired
    private DoctorTreatmentRepository scheduleRepository;
    @Autowired
    private PatientRepository patientRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private Long doctorId;
    private Long patientNo;
    private Long scheduleId;

    @BeforeEach
    void setUp() {
        actAs(HOME);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM audit_log");
        int id = sequence++;
        UserEntity doctor = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR).accountStatus(AccountStatus.ACTIVE).loginId(LoginId.of("schedule" + id))
                .password(Password.fromEncrypted("encoded-password")).name("정해인").gender(Gender.FEMALE)
                .email(Email.of("schedule" + id + "@example.com")).telNum(PhoneNumber.of("010-7400-" + id)).build());
        PatientEntity patient = PatientEntity.builder()
                .patientNo(PatientNumber.of((long) (920000 + id))).patientName("남도현")
                .patientRrn(ResidentRegistrationNumber.of("900101-1" + (920000 + id))).patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1)).patientEmail(Email.of("patient" + id + "@example.com"))
                .patientTel(PhoneNumber.of("010-7500-" + id)).isForeign(false).build();
        patient.setInttCd(HOME);
        patientRepository.saveAndFlush(patient);
        doctorId = doctor.getId();
        patientNo = patient.getPatientNo().getValue();
        scheduleId = scheduleRepository.saveAndFlush(DoctorTreatmentEntity.builder()
                .patientEntity(patient).userEntity(doctor)
                .doctorTreatmentStart(START).doctorTreatmentEnd(START.plusMinutes(30)).build()).getDoctorTreatmentId();
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("의사 일정 조회 네 가지를 부르면 실제 MySQL 에 조회 기록이 한 줄씩 커밋된다")
    void fourReadsAreCommitted() {
        // given
        LocalDateTime end = START.plusDays(1);

        // when
        DoctorTreatmentResponse one = scheduleService.readDoctorTreatment(READER, scheduleId, "외래 진료");
        List<DoctorTreatmentResponse> byDoctor = scheduleService.readDoctorTreatmentsByDoctor(READER, doctorId, null);
        List<DoctorTreatmentResponse> byPatient = scheduleService.readDoctorTreatmentsByPatient(READER, patientNo, null);
        List<DoctorTreatmentResponse> byPeriod = scheduleService.readDoctorTreatmentsByPeriod(READER, doctorId, START, end, "일정 확인");

        // then
        assertThat(one.getDoctorTreatmentId()).isEqualTo(scheduleId);
        assertThat(List.of(byDoctor.size(), byPatient.size(), byPeriod.size())).containsOnly(1);
        assertThat(records()).containsExactly(
                "9 READ DoctorTreatment " + scheduleId + " SUCCESS 외래 진료",
                "9 READ DoctorTreatment doctor:" + doctorId + " SUCCESS 없음",
                "9 READ DoctorTreatment patient:" + patientNo + " SUCCESS 없음",
                "9 READ DoctorTreatment doctor:" + doctorId + ":" + START + "~" + end + " SUCCESS 일정 확인");
    }

    @Test
    @DisplayName("다른 병원의 일정은 404 이고 사유가 200자를 넘으면 거절하며 둘 다 조회 기록이 남지 않는다")
    void refusedReadsLeaveNoRecord() {
        // given
        String longReason = "가".repeat(201);

        // when
        Throwable tooLong = catchThrowable(() -> scheduleService.readDoctorTreatment(READER, scheduleId, longReason));
        actAs(OTHER);
        Throwable hidden = catchThrowable(() -> scheduleService.readDoctorTreatment(READER, scheduleId, null));

        // then
        assertThat(tooLong).isInstanceOf(ValidationException.class);
        assertThat(hidden).isInstanceOf(NotFoundException.class);
        assertThat(records()).isEmpty();
    }

    private List<String> records() {
        return jdbc.queryForList("SELECT CONCAT_WS(' ', user_id, action_type, entity_type, entity_id, outcome, COALESCE(reason, '없음')) FROM audit_log ORDER BY id", String.class);
    }

    private static void actAs(String institution) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }
}
