package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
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
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.reservation.dto.ReservationCreateRequest;
import com.sleekydz86.emrclinical.reservation.dto.ReservationUpdateRequest;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class ReservationInstitutionMySqlTest {

    private static final String HOME = "R001";
    private static final String OTHER = "R002";
    private static long sequence = 700000L;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
    }

    @Autowired
    private ReservationService reservationService;
    @Autowired
    private CheckInService checkInService;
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
    void enterHome() throws Exception {
        try (var connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
        }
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

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    private Long doctorIn(String institutionCode) {
        long id = sequence++;
        DepartmentEntity department = departmentRepository.saveAndFlush(DepartmentEntity.builder()
                .code("R" + id).name("내과" + id).type(DepartmentType.CLINICAL).build());
        UserEntity user = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .department(department)
                .loginId(LoginId.of("rsv" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당의사")
                .gender(Gender.MALE)
                .email(Email.of("rsv" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-4545-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity institution = institutionRepository.findByInstitutionCode(institutionCode)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institutionCode).institutionName("기관" + institutionCode).build()));
        userInstitutionRepository.saveAndFlush(
                UserInstitution.builder().user(user).institution(institution).isPrimary(true).build());
        return user.getId();
    }

    private Long patientIn(String institution) {
        long id = sequence++;
        jdbc().update("INSERT IGNORE INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
        enter(institution);
        Long patientNo = patientService.registerPatient(PatientRegisterRequest.of("이서준", String.format("900101-1%06d", id),
                "M", LocalDate.of(1990, 1, 1), "rsv-patient" + id + "@example.com",
                "010-6767-" + String.format("%04d", id % 10000), "N", null)).getPatientNoValue();
        enter(HOME);
        return patientNo;
    }

    private static LocalDateTime later() {
        return LocalDateTime.now().plusHours(1).truncatedTo(ChronoUnit.MINUTES);
    }

    private static ReservationCreateRequest request(Long patientNo) {
        ReservationCreateRequest request = new ReservationCreateRequest();
        request.setPatientNo(patientNo);
        request.setReservationDate(later());
        return request;
    }

    private Long storedReservation(Long patientNo, Long userId, String institution, String status, LocalDateTime when) {
        jdbc().update("INSERT INTO reservation (patient_no, user_id, reservation_datetime, reservation_status, intt_cd) "
                + "VALUES (?, ?, ?, ?, ?)", patientNo, userId, when, status, institution);
        return jdbc().queryForObject("SELECT MAX(reservation_id) FROM reservation", Long.class);
    }

    private String status(Long reservationId) {
        return jdbc().queryForObject("SELECT reservation_status FROM reservation WHERE reservation_id = ?",
                String.class, reservationId);
    }

    private long count(String table, Long patientNo) {
        Long found = jdbc().queryForObject("SELECT COUNT(*) FROM " + table + " WHERE patient_no = ?", Long.class, patientNo);
        return found == null ? 0 : found;
    }

    @Test
    @DisplayName("다른 기관 환자로는 예약을 등록할 수 없고 예약이 남지 않는다")
    void foreignPatientCannotBeReserved() {
        // given
        Long doctor = doctorIn(HOME);
        Long foreignPatient = patientIn(OTHER);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request(foreignPatient), doctor));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(count("reservation", foreignPatient)).isZero();
    }

    @Test
    @DisplayName("현재 기관 소속이 아닌 담당자로는 예약을 등록할 수 없고 예약이 남지 않는다")
    void foreignUserCannotReserve() {
        // given
        Long foreignDoctor = doctorIn(OTHER);
        Long patientNo = patientIn(HOME);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request(patientNo), foreignDoctor));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(count("reservation", patientNo)).isZero();
    }

    @Test
    @DisplayName("현재 기관이 없는 관리자는 예약을 등록할 수 없고 예약이 남지 않는다")
    void administratorWithoutInstitutionCannotReserve() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request(patientNo), doctor));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertThat(count("reservation", patientNo)).isZero();
    }

    @Test
    @DisplayName("병원을 고른 관리자가 담당의 없이 등록하면 거절되고 담당의를 고른 예약은 접수까지 이어진다")
    void administratorMustChooseDoctorSoReservationCanBecomeCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long withoutDoctor = patientIn(HOME);
        Long withDoctor = patientIn(HOME);
        TenantContext.setAdmin(true);
        ReservationCreateRequest chosen = request(withDoctor);
        org.springframework.test.util.ReflectionTestUtils.setField(chosen, "userId", doctor);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request(withoutDoctor), 9001L));
        Long reservationId = reservationService.createReservation(chosen, 9001L).getReservationId();
        reservationService.confirmReservation(reservationId);
        reservationService.completeReservation(reservationId);

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(count("reservation", withoutDoctor)).isZero();
        assertThat(count("check_in", withDoctor)).isEqualTo(1);
    }

    @Test
    @DisplayName("예약에 다른 기관 환자가 연결돼 있으면 접수로 넘어가지 않고 예약 상태도 그대로다")
    void reservationWithForeignPatientDoesNotBecomeCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long foreignPatient = patientIn(OTHER);
        Long reservationId = storedReservation(foreignPatient, doctor, HOME, "CONFIRMED", later());

        // when
        Throwable thrown = catchThrowable(() -> reservationService.completeReservation(reservationId));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
        assertThat(count("check_in", foreignPatient)).isZero();
    }

    @Test
    @DisplayName("예약 담당자가 현재 기관 소속이 아니면 접수로 넘어가지 않고 예약 상태도 그대로다")
    void reservationWithForeignDoctorDoesNotBecomeCheckIn() {
        // given
        Long foreignDoctor = doctorIn(OTHER);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, foreignDoctor, HOME, "CONFIRMED", later());

        // when
        Throwable thrown = catchThrowable(() -> reservationService.completeReservation(reservationId));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
        assertThat(count("check_in", patientNo)).isZero();
    }

    @Test
    @DisplayName("접수 번호로 예약을 완료할 때 같은 환자의 다른 기관 예약은 바뀌지 않는다")
    void completingByCheckInLeavesForeignReservationUntouched() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long departmentId = jdbc().queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, doctor);
        Long checkInId = checkInService.createCheckIn(patientNo, doctor, departmentId).getCheckInId();
        LocalDateTime today = LocalDate.now().atTime(23, 0);
        Long foreignReservation = storedReservation(patientNo, null, OTHER, "CONFIRMED", today);
        Long homeReservation = storedReservation(patientNo, doctor, HOME, "CONFIRMED", today.plusMinutes(10));

        // when
        Throwable thrown = catchThrowable(() -> reservationService.completeReservationByCheckInId(checkInId));

        // then
        assertThat(status(foreignReservation)).isEqualTo("CONFIRMED");
        assertThat(thrown).isNull();
        assertThat(status(homeReservation)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("다른 기관 예약은 확인과 완료와 변경과 취소가 모두 거절되고 상태가 그대로다")
    void foreignReservationCannotBeChanged() {
        // given
        Long foreignDoctor = doctorIn(OTHER);
        Long foreignPatient = patientIn(OTHER);
        Long reservationId = storedReservation(foreignPatient, foreignDoctor, OTHER, "PENDING", later());

        // when
        Throwable confirm = catchThrowable(() -> reservationService.confirmReservation(reservationId));
        Throwable complete = catchThrowable(() -> reservationService.completeReservation(reservationId));
        Throwable update = catchThrowable(() -> reservationService.updateReservation(reservationId, new ReservationUpdateRequest()));
        Throwable cancel = catchThrowable(() -> reservationService.cancelReservation(reservationId, "일정 변경"));

        // then
        assertThat(List.of(confirm, complete, update, cancel)).allMatch(NotFoundException.class::isInstance);
        assertThat(status(reservationId)).isEqualTo("PENDING");
        assertThat(count("check_in", foreignPatient)).isZero();
    }

    @Test
    @DisplayName("같은 기관이면 예약 등록과 확인과 완료를 거쳐 접수가 한 건 생기고 기관 코드가 같다")
    void homeReservationBecomesCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);

        // when
        Long reservationId = reservationService.createReservation(request(patientNo), doctor).getReservationId();
        reservationService.confirmReservation(reservationId);
        reservationService.completeReservation(reservationId);

        // then
        assertThat(status(reservationId)).isEqualTo("COMPLETED");
        assertThat(count("check_in", patientNo)).isEqualTo(1L);
        assertThat(jdbc().queryForObject("SELECT intt_cd FROM check_in WHERE patient_no = ?", String.class, patientNo))
                .isEqualTo(HOME);
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.sleekydz86.emrclinical.checkin.service.AvailableDoctorSource dutySource;

    @Test
    @DisplayName("예약한 의사가 근무 중이 아니면 접수는 담당의 없이 대기로 남고 예약의 의사는 그대로다")
    void offDutyReservationDoctorIsNotAssigned() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = reservationService.createReservation(request(patientNo), doctor).getReservationId();
        reservationService.confirmReservation(reservationId);

        // when
        reservationService.completeReservation(reservationId);

        // then
        assertThat(storedDoctor("check_in", patientNo)).isNull();
        assertThat(storedDoctor("reservation", patientNo)).isEqualTo(doctor);
        assertThat(jdbc().queryForObject("SELECT check_in_status FROM check_in WHERE patient_no = ?", String.class, patientNo)).isEqualTo("PENDING");
    }

    private Long storedDoctor(String table, Long patientNo) {
        return jdbc().queryForObject("SELECT user_id FROM " + table + " WHERE patient_no = ?", Long.class, patientNo);
    }

    @Test
    @DisplayName("등록한 직원과 다른 담당의를 고르면 예약과 이어진 접수에 고른 담당의가 저장된다")
    void chosenDoctorIsStored() {
        // given
        Long registrar = doctorIn(HOME);
        Long chosen = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        ReservationCreateRequest request = request(patientNo);
        request.setUserId(chosen);
        org.mockito.Mockito.when(dutySource.isOnDuty(HOME, chosen)).thenReturn(true);

        // when
        Long reservationId = reservationService.createReservation(request, registrar).getReservationId();
        reservationService.confirmReservation(reservationId);
        reservationService.completeReservation(reservationId);

        // then
        assertThat(storedDoctor("reservation", patientNo)).isEqualTo(chosen);
        assertThat(storedDoctor("check_in", patientNo)).isEqualTo(chosen);
    }

    @Test
    @DisplayName("담당의를 고르지 않으면 지금처럼 등록한 직원이 담당자로 저장된다")
    void registrarIsStoredWhenDoctorIsNotChosen() {
        // given
        Long registrar = doctorIn(HOME);
        Long patientNo = patientIn(HOME);

        // when
        reservationService.createReservation(request(patientNo), registrar);

        // then
        assertThat(storedDoctor("reservation", patientNo)).isEqualTo(registrar);
    }

    @Test
    @DisplayName("다른 기관 의사를 담당의로 고르면 거절되고 예약이 남지 않는다")
    void foreignDoctorCannotBeChosen() {
        // given
        Long registrar = doctorIn(HOME);
        Long foreignDoctor = doctorIn(OTHER);
        Long patientNo = patientIn(HOME);
        ReservationCreateRequest request = request(patientNo);
        request.setUserId(foreignDoctor);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request, registrar));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(count("reservation", patientNo)).isZero();
    }

    @Test
    @DisplayName("다른 기관에서 등록하는 직원은 우리 기관 의사를 골라도 예약을 등록할 수 없다")
    void foreignRegistrarCannotReserveWithHomeDoctor() {
        // given
        Long foreignRegistrar = doctorIn(OTHER);
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        ReservationCreateRequest request = request(patientNo);
        request.setUserId(doctor);

        // when
        Throwable thrown = catchThrowable(() -> reservationService.createReservation(request, foreignRegistrar));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(count("reservation", patientNo)).isZero();
    }
}
