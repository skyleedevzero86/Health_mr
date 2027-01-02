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
        LocalDateTime today = LocalDate.now().atTime(23, 0);
        Long foreignReservation = storedReservation(patientNo, null, OTHER, "CONFIRMED", today);
        Long homeReservation = storedReservation(patientNo, doctor, HOME, "CONFIRMED", today.plusMinutes(10));
        Long checkInId = checkInService.createCheckIn(patientNo, doctor, departmentId, homeReservation).getCheckInId();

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

    @Autowired
    private com.sleekydz86.emrclinical.treatment.service.TreatmentService treatmentService;
    @Autowired
    private com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository treatmentRepository;
    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private static LocalDateTime todayAt(int minute) {
        return LocalDate.now().atTime(23, minute);
    }

    private Long startedTreatment(Long patientNo, Long doctor) {
        return startedTreatment(patientNo, doctor, null);
    }

    private Long startedTreatment(Long patientNo, Long doctor, Long reservationId) {
        Long departmentId = jdbc().queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, doctor);
        var checkIn = checkInService.createCheckIn(patientNo, doctor, departmentId, reservationId);
        var treatment = com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity.builder()
                .checkInEntity(checkIn).patientEntity(checkIn.getPatientEntity())
                .treatmentDoc(userRepository.findById(doctor).orElseThrow())
                .treatmentType(com.sleekydz86.emrclinical.types.TreatmentType.OUTPATIENT).build();
        treatment.start();
        return treatmentRepository.saveAndFlush(treatment).getTreatmentId();
    }

    private void completeTreatment(Long treatmentId) {
        var request = new com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest();
        request.setRevisionNo(0);
        treatmentService.completeTreatment(jdbc().queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?",
                Long.class, treatmentId), treatmentId, request);
    }

    private String treatmentStatus(Long treatmentId) {
        return jdbc().queryForObject("SELECT treatment_status FROM treatments WHERE treatment_id = ?", String.class, treatmentId);
    }

    private Throwable whileReservationIsChanging(Long reservationId, String status, Runnable action) throws Exception {
        try (var connection = dataSource.getConnection();
             var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("UPDATE reservation SET reservation_status = ? WHERE reservation_id = ?")) {
                statement.setString(1, status);
                statement.setLong(2, reservationId);
                statement.executeUpdate();
            }
            var running = executor.submit(() -> {
                enter(HOME);
                try {
                    return catchThrowable(action::run);
                } finally {
                    TenantContext.clear();
                }
            });
            Thread.sleep(1500);
            boolean waited = !running.isDone();
            connection.commit();
            connection.setAutoCommit(true);
            Throwable result = running.get(20, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(waited).as("바뀌는 중인 예약을 기다려야 한다").isTrue();
            return result;
        }
    }

    @Test
    @DisplayName("연결된 예약이 확인 전 상태면 진료는 완료되고 예약은 대기로 남는다")
    void pendingReservationDoesNotBlockTreatmentCompletion() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long pending = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, pending);
        jdbc().update("UPDATE reservation SET reservation_status = 'PENDING' WHERE reservation_id = ?", pending);

        // when
        Throwable thrown = catchThrowable(() -> completeTreatment(treatmentId));

        // then
        assertThat(thrown).isNull();
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(pending)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("같은 진료과 예약이 여럿이어도 접수할 때 고른 예약만 완료된다")
    void onlyChosenReservationIsCompleted() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long pending = storedReservation(patientNo, doctor, HOME, "PENDING", todayAt(0));
        Long later = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(20));
        Long earlier = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        Long treatmentId = startedTreatment(patientNo, doctor, later);

        // when
        Throwable thrown = catchThrowable(() -> completeTreatment(treatmentId));

        // then
        assertThat(thrown).isNull();
        assertThat(List.of(status(pending), status(earlier), status(later))).containsExactly("PENDING", "CONFIRMED", "COMPLETED");
    }

    @Test
    @DisplayName("한 진료과의 진료를 완료해도 같은 날 다른 진료과 예약은 바뀌지 않는다")
    void reservationOfOtherDepartmentIsUntouched() {
        // given
        Long doctor = doctorIn(HOME);
        Long otherDepartmentDoctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long chosen = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        Long other = storedReservation(patientNo, otherDepartmentDoctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, chosen);

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(status(chosen)).isEqualTo("COMPLETED");
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(other)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("접수로 이어진 예약이 이미 완료됐으면 같은 진료과의 다음 예약은 바뀌지 않는다")
    void nextReservationIsUntouchedWhenOriginIsAlreadyCompleted() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long origin = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, origin);
        jdbc().update("UPDATE reservation SET reservation_status = 'COMPLETED' WHERE reservation_id = ?", origin);
        Long next = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(next)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("진료 완료가 되돌려지면 함께 완료한 예약도 되돌아간다")
    void rollbackRestoresBothTreatmentAndReservation() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long confirmed = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, confirmed);

        // when
        transactionTemplate.executeWithoutResult(transaction -> {
            completeTreatment(treatmentId);
            transaction.setRollbackOnly();
        });

        // then
        assertThat(treatmentStatus(treatmentId)).isEqualTo("IN_PROGRESS");
        assertThat(status(confirmed)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("예약 취소가 먼저 끝나면 겹친 진료 완료가 취소를 덮어쓰지 않는다")
    void cancelledReservationIsNotOverwrittenByTreatmentCompletion() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long confirmed = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, confirmed);

        // when
        Throwable thrown = whileReservationIsChanging(confirmed, "CANCELLED", () -> completeTreatment(treatmentId));

        // then
        assertThat(thrown).isNull();
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(confirmed)).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("예약 완료가 먼저 끝나면 겹친 취소와 변경은 거절된다")
    void completedReservationIsNotOverwrittenByCancelOrUpdate() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long cancelling = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long updating = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        ReservationUpdateRequest change = new ReservationUpdateRequest();
        org.springframework.test.util.ReflectionTestUtils.setField(change, "reservationChangeCause", "일정 확인");

        // when
        Throwable cancel = whileReservationIsChanging(cancelling, "COMPLETED",
                () -> reservationService.cancelReservation(cancelling, "일정 변경"));
        Throwable update = whileReservationIsChanging(updating, "COMPLETED",
                () -> reservationService.updateReservation(updating, change));

        // then
        assertThat(List.of(cancel, update)).allMatch(com.sleekydz86.core.common.exception.custom.BusinessException.class::isInstance);
        assertThat(List.of(status(cancelling), status(updating))).containsOnly("COMPLETED");
    }

    @Test
    @DisplayName("취소한 예약과 같은 시각에는 다시 예약하거나 옮길 수 있고 살아 있는 예약과 같은 시각이면 거절된다")
    void cancelledTimeCanBeReservedAgain() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        ReservationCreateRequest request = request(patientNo);
        Long first = reservationService.createReservation(request, doctor).getReservationId();
        Throwable whileAlive = catchThrowable(() -> reservationService.createReservation(request, doctor));
        reservationService.cancelReservation(first, "일정 변경");
        Long moving = storedReservation(patientNo, doctor, HOME, "PENDING", request.getReservationDate().plusHours(2));
        ReservationUpdateRequest change = new ReservationUpdateRequest();
        org.springframework.test.util.ReflectionTestUtils.setField(change, "newReservationDate", request.getReservationDate());

        // when
        reservationService.updateReservation(moving, change);
        Long other = storedReservation(patientNo, doctor, HOME, "PENDING", request.getReservationDate().plusHours(3));
        Throwable moveToAlive = catchThrowable(() -> reservationService.updateReservation(other, change));
        Throwable afterMove = catchThrowable(() -> reservationService.createReservation(request, doctor));
        reservationService.cancelReservation(moving, "일정 변경");
        Long again = reservationService.createReservation(request, doctor).getReservationId();

        // then
        assertThat(List.of(whileAlive, moveToAlive, afterMove)).allMatch(com.sleekydz86.core.common.exception.custom.DuplicateException.class::isInstance);
        assertThat(List.of(status(first), status(moving), status(again))).containsExactly("CANCELLED", "CANCELLED", "PENDING");
        assertThat(count("reservation", patientNo)).isEqualTo(4);
    }

    private static ReservationUpdateRequest change(LocalDateTime when, String cause, String yn) {
        ReservationUpdateRequest change = new ReservationUpdateRequest();
        org.springframework.test.util.ReflectionTestUtils.setField(change, "newReservationDate", when);
        org.springframework.test.util.ReflectionTestUtils.setField(change, "reservationChangeCause", cause);
        org.springframework.test.util.ReflectionTestUtils.setField(change, "reservationYn", yn);
        return change;
    }

    private static List<Throwable> atOnce(String firstHome, Runnable first, String secondHome, Runnable second) throws Exception {
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var running = java.util.stream.Stream.of(java.util.Map.entry(firstHome, first), java.util.Map.entry(secondHome, second))
                    .map(work -> executor.submit(() -> {
                        enter(work.getKey());
                        try {
                            start.await(20, java.util.concurrent.TimeUnit.SECONDS);
                            return catchThrowable(work.getValue()::run);
                        } finally {
                            TenantContext.clear();
                        }
                    })).toList();
            List<Throwable> results = new java.util.ArrayList<>();
            for (var each : running) {
                results.add(each.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private long alive(Long patientNo, LocalDateTime when) {
        return jdbc().queryForObject("SELECT COUNT(*) FROM reservation WHERE patient_no = ? AND reservation_datetime = ? AND reservation_status <> 'CANCELLED'",
                Long.class, patientNo, when);
    }

    @Test
    @DisplayName("예약 시각을 그대로 보내고 사유만 바꾸거나 취소해도 이미 예약된 시간이라고 거절되지 않는다")
    void reasonCanChangeWhileTimeStays() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        LocalDateTime when = later();
        Long reservation = storedReservation(patientNo, doctor, HOME, "CONFIRMED", when);

        // when
        Throwable reasonOnly = catchThrowable(() -> reservationService.updateReservation(reservation, change(when, "보호자 동행", null)));
        String reason = jdbc().queryForObject("SELECT reservation_change_cause FROM reservation WHERE reservation_id = ?", String.class, reservation);
        String statusAfterReason = status(reservation);
        Throwable cancel = catchThrowable(() -> reservationService.updateReservation(reservation, change(when, "일정 변경", "N")));

        // then
        assertThat(reasonOnly).isNull();
        assertThat(reason).isEqualTo("보호자 동행");
        assertThat(statusAfterReason).isEqualTo("CONFIRMED");
        assertThat(cancel).isNull();
        assertThat(status(reservation)).isEqualTo("CANCELLED");
        assertThat(jdbc().queryForObject("SELECT reservation_datetime FROM reservation WHERE reservation_id = ?", LocalDateTime.class, reservation)).isEqualTo(when);
    }

    @Test
    @DisplayName("같은 환자의 같은 시각 예약을 동시에 등록하면 한 건만 남고 나머지는 중복으로 거절된다")
    void sameTimeCannotBeReservedTwiceAtOnce() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        List<Long> kept = new java.util.ArrayList<>();
        List<Throwable> refused = new java.util.ArrayList<>();

        // when
        for (int round = 0; round < 10; round++) {
            Long patientNo = patientIn(HOME);
            ReservationCreateRequest request = request(patientNo);
            Runnable create = () -> reservationService.createReservation(request, doctor);
            atOnce(HOME, create, HOME, create).stream().filter(java.util.Objects::nonNull).forEach(refused::add);
            kept.add(alive(patientNo, request.getReservationDate()));
        }

        // then
        assertThat(kept).containsOnly(1L);
        assertThat(refused).hasSize(10).allMatch(com.sleekydz86.core.common.exception.custom.DuplicateException.class::isInstance);
    }

    @Test
    @DisplayName("두 예약을 같은 시각으로 동시에 옮기거나 옮기는 동안 새로 등록해도 그 시각에는 한 건만 남는다")
    void movesToSameTimeLeaveOne() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        List<Long> kept = new java.util.ArrayList<>();
        List<Throwable> refused = new java.util.ArrayList<>();

        // when
        for (int round = 0; round < 10; round++) {
            Long patientNo = patientIn(HOME);
            ReservationCreateRequest request = request(patientNo);
            LocalDateTime when = request.getReservationDate();
            Long first = storedReservation(patientNo, doctor, HOME, "PENDING", when.plusHours(1));
            Long second = storedReservation(patientNo, doctor, HOME, "CONFIRMED", when.plusHours(2));
            Runnable move = () -> reservationService.updateReservation(first, change(when, "일정 변경", null));
            Runnable other = round % 2 == 0 ? () -> reservationService.updateReservation(second, change(when, "일정 변경", null))
                    : () -> reservationService.createReservation(request, doctor);
            atOnce(HOME, move, HOME, other).stream().filter(java.util.Objects::nonNull).forEach(refused::add);
            kept.add(alive(patientNo, when));
        }

        // then
        assertThat(kept).containsOnly(1L);
        assertThat(refused).hasSize(10).allMatch(com.sleekydz86.core.common.exception.custom.DuplicateException.class::isInstance);
    }

    @Test
    @DisplayName("같은 예약의 변경과 취소가 겹치면 결과는 늘 취소이고 거절되는 것은 늦은 변경뿐이다")
    void changeAndCancelAtOnceEndCancelled() throws Exception {
        // given
        Long doctor = doctorIn(HOME);

        for (int round = 0; round < 10; round++) {
            Long patientNo = patientIn(HOME);
            LocalDateTime before = later();
            LocalDateTime after = before.plusHours(1);
            Long reservation = storedReservation(patientNo, doctor, HOME, "PENDING", before);

            // when
            List<Throwable> results = atOnce(HOME, () -> reservationService.updateReservation(reservation, change(after, "일정 변경", null)),
                    HOME, () -> reservationService.cancelReservation(reservation, "환자 요청"));

            // then
            assertThat(results.get(1)).isNull();
            assertThat(status(reservation)).isEqualTo("CANCELLED");
            LocalDateTime stored = jdbc().queryForObject("SELECT reservation_datetime FROM reservation WHERE reservation_id = ?", LocalDateTime.class, reservation);
            if (results.get(0) == null) {
                assertThat(stored).isEqualTo(after);
            } else {
                assertThat(results.get(0)).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
                assertThat(stored).isEqualTo(before);
            }
            assertThat(jdbc().queryForObject("SELECT reservation_change_cause FROM reservation WHERE reservation_id = ?", String.class, reservation)).isEqualTo("환자 요청");
        }
    }

    @Test
    @DisplayName("휴진 확인이 없는 구성에서 같은 환자의 접수와 예약 등록과 예약 변경을 함께 보내도 모두 끝난다")
    void reservationAndCheckInAtOnceBothFinish() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long department = departmentOf(doctor);
        List<Throwable> failures = new java.util.ArrayList<>();

        // when
        for (int round = 0; round < 30; round++) {
            Long patientNo = patientIn(HOME);
            ReservationCreateRequest request = request(patientNo);
            Long moving = storedReservation(patientNo, doctor, HOME, "PENDING", request.getReservationDate().plusHours(1));
            Runnable reserve = round % 2 == 0 ? () -> reservationService.createReservation(request, doctor)
                    : () -> reservationService.updateReservation(moving, change(request.getReservationDate(), "일정 변경", null));
            atOnce(HOME, reserve, HOME, () -> checkInService.createCheckIn(patientNo, doctor, department)).stream()
                    .filter(java.util.Objects::nonNull).forEach(failures::add);
        }

        // then
        assertThat(failures).isEmpty();
    }

    @Test
    @DisplayName("사유만 바꾸면 변경 안내를 보내지 않고 시각을 옮기면 변경 안내를 취소하면 취소 안내만 보낸다")
    void noticeMatchesWhatChanged() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        LocalDateTime when = later();
        Long reservation = storedReservation(patientNo, doctor, HOME, "PENDING", when);
        List<String> subjects = new java.util.ArrayList<>();
        org.mockito.Mockito.doAnswer(call -> subjects.add(call.getArgument(1))).when(mailService)
                .send(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());

        // when
        reservationService.updateReservation(reservation, change(when, "보호자 동행", null));
        List<String> afterReason = List.copyOf(subjects);
        reservationService.updateReservation(reservation, change(when.plusHours(1), "일정 변경", null));
        List<String> afterMove = List.copyOf(subjects);
        reservationService.updateReservation(reservation, change(when.plusHours(1), "환자 요청", "N"));

        // then
        assertThat(afterReason).isEmpty();
        assertThat(afterMove).singleElement().asString().contains("변경");
        assertThat(subjects).hasSize(2);
        assertThat(subjects.get(1)).contains("취소");
    }

    @Test
    @DisplayName("다른 병원의 같은 시각 예약은 우리 병원 예약을 막지 않고 바뀌지도 않는다")
    void otherHospitalReservationDoesNotInterfere() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long otherDoctor = doctorIn(OTHER);
        Long patientNo = patientIn(HOME);
        Long otherPatient = patientIn(OTHER);
        ReservationCreateRequest request = request(patientNo);
        ReservationCreateRequest otherRequest = request(otherPatient);
        otherRequest.setReservationDate(request.getReservationDate());
        Long foreign = storedReservation(patientNo, otherDoctor, OTHER, "CONFIRMED", request.getReservationDate());

        // when
        List<Throwable> results = atOnce(HOME, () -> reservationService.createReservation(request, doctor),
                OTHER, () -> reservationService.createReservation(otherRequest, otherDoctor));

        // then
        assertThat(results).containsOnlyNulls();
        assertThat(status(foreign)).isEqualTo("CONFIRMED");
        assertThat(jdbc().queryForList("SELECT intt_cd FROM reservation WHERE patient_no IN (?, ?) ORDER BY intt_cd", String.class, patientNo, otherPatient))
                .containsExactly(HOME, OTHER, OTHER);
    }

    @Test
    @DisplayName("확인 전이거나 취소된 예약을 완료하거나 완료된 예약을 확인하면 업무 오류로 거절된다")
    void invalidReservationTransitionsAreBusinessErrors() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long pending = storedReservation(patientNo, doctor, HOME, "PENDING", todayAt(0));
        Long cancelled = storedReservation(patientNo, doctor, HOME, "CANCELLED", todayAt(10));
        Long completed = storedReservation(patientNo, doctor, HOME, "COMPLETED", todayAt(20));

        // when
        List<Throwable> thrown = List.of(
                catchThrowable(() -> reservationService.completeReservation(pending)),
                catchThrowable(() -> reservationService.completeReservation(cancelled)),
                catchThrowable(() -> reservationService.confirmReservation(completed)));

        // then
        assertThat(thrown).allMatch(com.sleekydz86.core.common.exception.custom.BusinessException.class::isInstance);
        assertThat(List.of(status(pending), status(cancelled), status(completed)))
                .containsExactly("PENDING", "CANCELLED", "COMPLETED");
        assertThat(count("check_in", patientNo)).isZero();
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.sleekydz86.core.notification.service.NotificationService mailService;

    private Long clerkIn(String institution) {
        Long id = doctorIn(institution);
        jdbc().update("UPDATE `user` SET role = 'STAFF' WHERE id = ?", id);
        return id;
    }

    @Test
    @DisplayName("원무가 담당의 없이 등록한 예약과 담당자가 없는 예약도 접수할 때 고르면 진료 완료와 함께 완료된다")
    void chosenReservationWithoutDoctorIsCompleted() {
        // given
        Long doctor = doctorIn(HOME);
        Long clerk = clerkIn(HOME);
        Long byClerk = patientIn(HOME);
        Long withoutUser = patientIn(HOME);
        Long clerkReservation = storedReservation(byClerk, clerk, HOME, "CONFIRMED", todayAt(0));
        Long emptyReservation = storedReservation(withoutUser, null, HOME, "CONFIRMED", todayAt(0));
        Long firstTreatment = startedTreatment(byClerk, doctor, clerkReservation);
        Long secondTreatment = startedTreatment(withoutUser, doctor, emptyReservation);

        // when
        completeTreatment(firstTreatment);
        completeTreatment(secondTreatment);

        // then
        assertThat(List.of(status(clerkReservation), status(emptyReservation))).containsOnly("COMPLETED");
    }

    @Test
    @DisplayName("진료과를 알 수 없는 예약이 함께 있어도 고른 예약만 완료되고 나머지는 그대로다")
    void otherReservationsAreUntouchedEvenWithoutDepartment() {
        // given
        Long doctor = doctorIn(HOME);
        Long otherDepartmentDoctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long chosen = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(20));
        Long treatmentId = startedTreatment(patientNo, doctor, chosen);
        Long unknown = storedReservation(patientNo, clerkIn(HOME), HOME, "CONFIRMED", todayAt(0));
        Long other = storedReservation(patientNo, otherDepartmentDoctor, HOME, "CONFIRMED", todayAt(10));

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(chosen)).isEqualTo("COMPLETED");
        assertThat(List.of(status(unknown), status(other))).containsOnly("CONFIRMED");
    }

    @Test
    @DisplayName("접수한 다음 날 진료를 완료해도 접수할 때 고른 예약이 완료된다")
    void overnightTreatmentCompletesReservationOfCheckInDay() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long fromYesterday = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        Long treatmentId = startedTreatment(patientNo, doctor, fromYesterday);
        LocalDateTime yesterday = todayAt(10).minusDays(1);
        jdbc().update("UPDATE check_in SET check_in_date = ? WHERE patient_no = ?", yesterday, patientNo);
        jdbc().update("UPDATE reservation SET reservation_datetime = ? WHERE reservation_id = ?", yesterday, fromYesterday);
        Long today = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(status(fromYesterday)).isEqualTo("COMPLETED");
        assertThat(status(today)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("같은 예약을 동시에 두 번 완료하면 접수는 한 건만 생긴다")
    void concurrentCompletionCreatesOneCheckIn() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long confirmed = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        var start = new java.util.concurrent.CountDownLatch(1);

        // when
        List<Throwable> failures = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var running = java.util.stream.IntStream.range(0, 2).mapToObj(i -> executor.submit(() -> {
                enter(HOME);
                try {
                    start.await();
                    return catchThrowable(() -> reservationService.completeReservation(confirmed));
                } finally {
                    TenantContext.clear();
                }
            })).toList();
            start.countDown();
            for (var each : running) {
                Throwable thrown = each.get(20, java.util.concurrent.TimeUnit.SECONDS);
                if (thrown != null) {
                    failures.add(thrown);
                }
            }
        }

        // then
        assertThat(failures).singleElement().isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(count("check_in", patientNo)).isEqualTo(1L);
        assertThat(status(confirmed)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("예약 취소 안내 메일은 저장이 끝난 뒤에 보내고 되돌려지면 보내지 않는다")
    void cancellationMailIsSentOnlyAfterCommit() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long kept = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long cancelled = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        List<String> statusWhenSent = new java.util.ArrayList<>();
        org.mockito.Mockito.doAnswer(call -> statusWhenSent.add(status(cancelled))).when(mailService)
                .send(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());

        // when
        transactionTemplate.executeWithoutResult(transaction -> {
            reservationService.cancelReservation(kept, "일정 변경");
            transaction.setRollbackOnly();
        });
        int sentAfterRollback = statusWhenSent.size();
        reservationService.cancelReservation(cancelled, "일정 변경");

        // then
        assertThat(sentAfterRollback).isZero();
        assertThat(statusWhenSent).containsExactly("CANCELLED");
        assertThat(status(kept)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("예약을 고르지 않은 접수는 날짜와 진료과가 같아도 예약을 완료하지 않는다")
    void unlinkedCheckInNeverCompletesReservation() {
        // given
        Long doctor = doctorIn(HOME);
        Long sameDepartment = patientIn(HOME);
        Long withoutDoctor = patientIn(HOME);
        Long firstTreatment = startedTreatment(sameDepartment, doctor);
        Long secondTreatment = startedTreatment(withoutDoctor, doctor);
        Long first = storedReservation(sameDepartment, doctor, HOME, "CONFIRMED", todayAt(0));
        Long second = storedReservation(withoutDoctor, null, HOME, "CONFIRMED", todayAt(0));

        // when
        completeTreatment(firstTreatment);
        completeTreatment(secondTreatment);

        // then
        assertThat(List.of(treatmentStatus(firstTreatment), treatmentStatus(secondTreatment))).containsOnly("COMPLETED");
        assertThat(List.of(status(first), status(second))).containsOnly("CONFIRMED");
    }

    private Long departmentOf(Long doctor) {
        return jdbc().queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, doctor);
    }

    private long activeCheckIns(Long reservationId) {
        return jdbc().queryForObject("SELECT COUNT(*) FROM check_in WHERE reservation_id = ? AND dup_slot = 1", Long.class, reservationId);
    }

    @Test
    @DisplayName("다른 병원과 다른 환자와 확인 전과 취소와 다른 날과 다른 진료과 예약은 접수에 연결할 수 없다")
    void unrelatedReservationCannotBeConnected() {
        // given
        Long doctor = doctorIn(HOME);
        Long otherDoctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long otherPatient = patientIn(HOME);
        Long foreign = storedReservation(patientNo, null, OTHER, "CONFIRMED", todayAt(0));
        List<Long> refused = List.of(
                storedReservation(otherPatient, doctor, HOME, "CONFIRMED", todayAt(0)),
                storedReservation(patientNo, doctor, HOME, "PENDING", todayAt(0)),
                storedReservation(patientNo, doctor, HOME, "CANCELLED", todayAt(1)),
                storedReservation(patientNo, doctor, HOME, "COMPLETED", todayAt(2)),
                storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0).plusDays(1)),
                storedReservation(patientNo, otherDoctor, HOME, "CONFIRMED", todayAt(3)));

        // when
        Throwable foreignThrown = catchThrowable(() -> checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), foreign));
        List<Throwable> thrown = refused.stream()
                .map(id -> catchThrowable(() -> checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), id))).toList();

        // then
        assertThat(foreignThrown).isInstanceOf(NotFoundException.class);
        assertThat(thrown).hasSize(6).allMatch(com.sleekydz86.core.common.exception.custom.BusinessException.class::isInstance);
        assertThat(count("check_in", patientNo)).isZero();
    }

    @Test
    @DisplayName("이미 접수된 예약은 다시 연결할 수 없고 접수를 취소하면 다시 연결할 수 있다")
    void reservationIsConnectedToOneActiveCheckIn() {
        // given
        Long first = doctorIn(HOME);
        Long second = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, null, HOME, "CONFIRMED", todayAt(0));
        Long checkInId = checkInService.createCheckIn(patientNo, first, departmentOf(first), reservationId).getCheckInId();

        // when
        Throwable again = catchThrowable(() -> checkInService.createCheckIn(patientNo, second, departmentOf(second), reservationId));
        checkInService.cancelCheckIn(checkInId);
        Long replacement = checkInService.createCheckIn(patientNo, second, departmentOf(second), reservationId).getReservationId();

        // then
        assertThat(again).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(replacement).isEqualTo(reservationId);
        assertThat(activeCheckIns(reservationId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("두 창구가 같은 예약을 동시에 접수해도 접수는 하나만 생긴다")
    void concurrentCheckInsShareOneReservation() throws Exception {
        // given
        Long first = doctorIn(HOME);
        Long second = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, null, HOME, "CONFIRMED", todayAt(0));
        var start = new java.util.concurrent.CyclicBarrier(2);

        // when
        List<Throwable> refused = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var running = java.util.stream.Stream.of(first, second).map(doctor -> executor.submit(() -> {
                Long department = departmentOf(doctor);
                enter(HOME);
                try {
                    start.await(20, java.util.concurrent.TimeUnit.SECONDS);
                    return catchThrowable(() -> checkInService.createCheckIn(patientNo, doctor, department, reservationId));
                } finally {
                    TenantContext.clear();
                }
            })).toList();
            for (var each : running) {
                Throwable thrown = each.get(30, java.util.concurrent.TimeUnit.SECONDS);
                if (thrown != null) {
                    refused.add(thrown);
                }
            }
        }

        // then
        assertThat(refused).singleElement().isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(activeCheckIns(reservationId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("이미 접수된 예약을 완료해도 접수가 하나 더 생기지 않는다")
    void completingConnectedReservationKeepsOneCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), reservationId);

        // when
        reservationService.completeReservation(reservationId);

        // then
        assertThat(status(reservationId)).isEqualTo("COMPLETED");
        assertThat(count("check_in", patientNo)).isEqualTo(1L);
    }

    @Test
    @DisplayName("예약을 완료해 만든 접수에는 그 예약 번호가 남는다")
    void checkInCreatedFromReservationKeepsItsNumber() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));

        // when
        reservationService.completeReservation(reservationId);

        // then
        assertThat(activeCheckIns(reservationId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("접수한 뒤 예약을 다른 날로 옮기면 오늘 진료를 완료해도 옮긴 예약은 완료되지 않는다")
    void movedReservationIsNotCompleted() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long treatmentId = startedTreatment(patientNo, doctor, reservationId);
        jdbc().update("UPDATE reservation SET reservation_datetime = ? WHERE reservation_id = ?", todayAt(0).plusDays(7), reservationId);

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("예약을 고르지 않은 접수가 있으면 예약을 완료해도 그 접수에 짐작으로 묶지 않고 거절한다")
    void completingReservationNeverConnectsUnlinkedCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor));
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));

        // when
        Throwable thrown = catchThrowable(() -> reservationService.completeReservation(reservationId));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.DuplicateException.class);
        assertThat(activeCheckIns(reservationId)).isZero();
        assertThat(count("check_in", patientNo)).isEqualTo(1L);
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("접수된 예약은 다른 날로 바꿀 수 없고 접수를 취소하면 바꿀 수 있으며 바꾼 뒤 옛 접수에 묶이지 않는다")
    void connectedReservationMovesOnlyAfterCheckInIsCancelled() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long checkInId = checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), reservationId).getCheckInId();
        ReservationUpdateRequest move = new ReservationUpdateRequest();
        move.setNewReservationDate(todayAt(0).plusDays(7));

        // when
        Throwable refused = catchThrowable(() -> reservationService.updateReservation(reservationId, move));
        checkInService.cancelCheckIn(checkInId);
        reservationService.updateReservation(reservationId, move);

        // then
        assertThat(refused).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(activeCheckIns(reservationId)).isZero();
        assertThat(jdbc().queryForObject("SELECT DATE(reservation_datetime) FROM reservation WHERE reservation_id = ?",
                LocalDate.class, reservationId)).isEqualTo(LocalDate.now().plusDays(7));
    }

    @Test
    @DisplayName("예약 취소가 먼저 끝나면 겹친 접수 연결은 거절되고 접수가 남지 않는다")
    void cancelledReservationIsNotConnectedByConcurrentCheckIn() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long department = departmentOf(doctor);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));

        // when
        Throwable thrown = whileReservationIsChanging(reservationId, "CANCELLED",
                () -> checkInService.createCheckIn(patientNo, doctor, department, reservationId));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(count("check_in", patientNo)).isZero();
        assertThat(status(reservationId)).isEqualTo("CANCELLED");
    }

    @Autowired
    private com.sleekydz86.emrclinical.reservation.repository.ReservationRepository reservationRepository;

    @Test
    @DisplayName("접수가 없는 두 환자의 예약을 동시에 완료해도 서로 막지 않고 접수가 하나씩 생긴다")
    void completingReservationsOfTwoNewPatientsDoesNotDeadlock() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long firstPatient = patientIn(HOME);
        Long secondPatient = patientIn(HOME);
        Long first = storedReservation(firstPatient, doctor, HOME, "CONFIRMED", todayAt(0));
        Long second = storedReservation(secondPatient, doctor, HOME, "CONFIRMED", todayAt(10));
        var bothLookedUp = new java.util.concurrent.CyclicBarrier(2);

        // when
        List<Throwable> thrown = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var running = java.util.stream.Stream.of(first, second).map(id -> executor.submit(() -> {
                enter(HOME);
                try {
                    return catchThrowable(() -> transactionTemplate.executeWithoutResult(transaction -> {
                        reservationRepository.findByIdAndInttCdForUpdate(id, HOME).orElseThrow();
                        assertThat(checkInService.hasActiveCheckInFor(id)).isFalse();
                        try {
                            bothLookedUp.await(20, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (Exception exception) {
                            throw new IllegalStateException(exception);
                        }
                        reservationService.completeReservation(id);
                    }));
                } finally {
                    TenantContext.clear();
                }
            })).toList();
            for (var each : running) {
                thrown.add(each.get(40, java.util.concurrent.TimeUnit.SECONDS));
            }
        }

        // then
        assertThat(thrown).containsOnlyNulls();
        assertThat(List.of(activeCheckIns(first), activeCheckIns(second))).containsOnly(1L);
    }

    @Test
    @DisplayName("다른 날 예약을 오늘 완료하면 접수는 생기지만 그 예약 번호로 묶지 않는다")
    void reservationOfOtherDayIsNotConnectedToTodayCheckIn() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long nextWeek = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0).plusDays(7));

        // when
        reservationService.completeReservation(nextWeek);

        // then
        assertThat(status(nextWeek)).isEqualTo("COMPLETED");
        assertThat(count("check_in", patientNo)).isEqualTo(1L);
        assertThat(activeCheckIns(nextWeek)).isZero();
    }

    @Test
    @DisplayName("원무가 등록한 예약은 원무의 진료과에 있는 다른 접수에 짐작으로 묶지 않는다")
    void clerkReservationIsNotConnectedByClerkDepartment() {
        // given
        Long clerk = clerkIn(HOME);
        Long patientNo = patientIn(HOME);
        checkInService.createCheckIn(patientNo, null, departmentOf(clerk));
        Long reservationId = storedReservation(patientNo, clerk, HOME, "CONFIRMED", todayAt(0));

        // when
        Throwable thrown = catchThrowable(() -> reservationService.completeReservation(reservationId));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.DuplicateException.class);
        assertThat(activeCheckIns(reservationId)).isZero();
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("접수에 다른 기관 예약 번호가 적혀 있어도 진료 완료가 그 예약을 바꾸지 않는다")
    void foreignReservationNumberIsIgnoredOnCompletion() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long treatmentId = startedTreatment(patientNo, doctor);
        Long foreign = storedReservation(patientNo, null, OTHER, "CONFIRMED", todayAt(0));
        jdbc().update("UPDATE check_in SET reservation_id = ? WHERE patient_no = ?", foreign, patientNo);

        // when
        completeTreatment(treatmentId);

        // then
        assertThat(treatmentStatus(treatmentId)).isEqualTo("COMPLETED");
        assertThat(status(foreign)).isEqualTo("CONFIRMED");
    }

    private static final String CANCEL_CHECK_IN_FIRST = "연결된 접수를 먼저 취소해 주세요";

    private Throwable cancelByUpdate(Long reservationId) {
        ReservationUpdateRequest request = new ReservationUpdateRequest();
        org.springframework.test.util.ReflectionTestUtils.setField(request, "reservationYn", "N");
        org.springframework.test.util.ReflectionTestUtils.setField(request, "reservationChangeCause", "일정 변경");
        return catchThrowable(() -> reservationService.updateReservation(reservationId, request));
    }

    private Throwable cancel(Long reservationId) {
        return catchThrowable(() -> reservationService.cancelReservation(reservationId, "일정 변경"));
    }

    private String checkInStatus(Long checkInId) {
        return jdbc().queryForObject("SELECT check_in_status FROM check_in WHERE check_in_id = ?", String.class, checkInId);
    }

    @Test
    @DisplayName("연결된 접수가 없거나 이미 취소됐으면 예약을 바로 취소한다")
    void reservationWithoutValidCheckInIsCancelled() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long notCheckedIn = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long released = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(10));
        Long releasedByUpdate = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(20));
        for (Long each : List.of(released, releasedByUpdate)) {
            checkInService.cancelCheckIn(checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), each).getCheckInId());
        }

        // when
        List<Throwable> thrown = java.util.Arrays.asList(cancel(notCheckedIn), cancel(released), cancelByUpdate(releasedByUpdate));

        // then
        assertThat(thrown).containsOnlyNulls();
        assertThat(List.of(status(notCheckedIn), status(released), status(releasedByUpdate))).containsOnly("CANCELLED");
    }

    @Test
    @DisplayName("진료 시작 전에 접수가 유효하면 예약 취소를 막고 접수는 그대로 두며 접수를 취소한 뒤에는 된다")
    void reservationWithWaitingCheckInIsNotCancelled() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long checkInId = checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), reservationId).getCheckInId();

        // when
        Throwable byCancel = cancel(reservationId);
        Throwable byUpdate = cancelByUpdate(reservationId);
        String reservationAfterRefusal = status(reservationId);
        String checkInAfterRefusal = checkInStatus(checkInId);
        checkInService.cancelCheckIn(checkInId);
        Throwable afterRelease = cancel(reservationId);

        // then
        assertThat(java.util.Arrays.asList(byCancel, byUpdate)).allSatisfy(thrown ->
                assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(CANCEL_CHECK_IN_FIRST));
        assertThat(reservationAfterRefusal).isEqualTo("CONFIRMED");
        assertThat(checkInAfterRefusal).isEqualTo("PENDING");
        assertThat(afterRelease).isNull();
        assertThat(status(reservationId)).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("접수를 마쳤어도 진료 기록이 없으면 접수를 먼저 취소하라고 안내하고 접수와 예약을 차례로 취소할 수 있다")
    void completedCheckInWithoutTreatmentCanBeReleased() {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long checkInId = completedCheckIn(patientNo, doctor, reservationId);

        // when
        Throwable refused = cancel(reservationId);
        checkInService.cancelCheckIn(checkInId);
        String reservationAfterCheckInCancel = status(reservationId);
        Throwable afterRelease = cancel(reservationId);

        // then
        assertThat(refused).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(CANCEL_CHECK_IN_FIRST);
        assertThat(checkInStatus(checkInId)).isEqualTo("CANCELLED");
        assertThat(reservationAfterCheckInCancel).isEqualTo("CONFIRMED");
        assertThat(afterRelease).isNull();
        assertThat(status(reservationId)).isEqualTo("CANCELLED");
    }

    private Long completedCheckIn(Long patientNo, Long doctor, Long reservationId) {
        Long checkInId = checkInService.createCheckIn(patientNo, doctor, departmentOf(doctor), reservationId).getCheckInId();
        checkInService.completeCheckIn(checkInId);
        return checkInId;
    }

    private Long registeredTreatment(Long checkInId, Long doctor) {
        var request = new com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest();
        org.springframework.test.util.ReflectionTestUtils.setField(request, "checkInId", checkInId);
        org.springframework.test.util.ReflectionTestUtils.setField(request, "doctorId", doctor);
        org.springframework.test.util.ReflectionTestUtils.setField(request, "treatmentType",
                com.sleekydz86.emrclinical.types.TreatmentType.OUTPATIENT);
        return treatmentService.createTreatment(request).getTreatmentId();
    }

    private long treatmentsOf(Long checkInId) {
        return jdbc().queryForObject("SELECT COUNT(*) FROM treatments WHERE check_in_id = ?", Long.class, checkInId);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.CsvSource({
            "PENDING, 진료 기록이 있어, 진료 기록이 있어",
            "CANCELLED, 진료 기록이 있어, 진료 기록이 있어",
            "IN_PROGRESS, 진료가 시작돼, 진료가 시작돼",
            "COMPLETED, 진료가 끝나, 진료가 끝나"
    })
    @DisplayName("진료 기록이 하나라도 있으면 접수와 예약 취소를 모두 막고 실제 이유를 알린다")
    void treatmentRecordBlocksCancellationWithReason(String treatment, String checkInReason, String reservationReason) {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));
        Long checkInId = completedCheckIn(patientNo, doctor, reservationId);
        Long treatmentId = registeredTreatment(checkInId, doctor);
        jdbc().update("UPDATE treatments SET treatment_status = ? WHERE treatment_id = ?", treatment, treatmentId);
        ReservationUpdateRequest move = new ReservationUpdateRequest();
        move.setNewReservationDate(todayAt(0).plusDays(7));

        // when
        Throwable checkInCancel = catchThrowable(() -> checkInService.cancelCheckIn(checkInId));
        List<Throwable> reservationCancel = java.util.Arrays.asList(cancel(reservationId), cancelByUpdate(reservationId));
        Throwable moved = catchThrowable(() -> reservationService.updateReservation(reservationId, move));

        // then
        assertThat(checkInCancel).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(checkInReason + " 접수를 취소할 수 없습니다.");
        assertThat(reservationCancel).allSatisfy(each ->
                assertThat(each).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(reservationReason + " 예약을 취소할 수 없습니다."));
        assertThat(moved).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(reservationReason + " 예약을 다른 날로 바꿀 수 없습니다.");
        assertThat(checkInStatus(checkInId)).isEqualTo("COMPLETED");
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
        assertThat(treatmentStatus(treatmentId)).isEqualTo(treatment);
    }

    @Test
    @DisplayName("취소한 접수로는 진료를 만들 수 없다")
    void cancelledCheckInCannotStartTreatment() {
        // given
        Long doctor = doctorIn(HOME);
        Long checkInId = completedCheckIn(patientIn(HOME), doctor, null);
        checkInService.cancelCheckIn(checkInId);

        // when
        Throwable thrown = catchThrowable(() -> registeredTreatment(checkInId, doctor));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(treatmentsOf(checkInId)).isZero();
    }

    private Throwable whileFirstIsSaving(Runnable first, Runnable second) throws Exception {
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var waiting = transactionTemplate.execute(transaction -> {
                first.run();
                var running = executor.submit(() -> {
                    enter(HOME);
                    try {
                        return catchThrowable(second::run);
                    } finally {
                        TenantContext.clear();
                    }
                });
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException exception) {
                    throw new IllegalStateException(exception);
                }
                assertThat(running.isDone()).as("먼저 저장 중인 쪽을 기다려야 한다").isFalse();
                return running;
            });
            return waiting.get(20, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName("접수 취소가 저장되는 중이면 겹친 진료 등록은 기다렸다가 거절된다")
    void treatmentWaitsForCheckInCancellation() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long checkInId = completedCheckIn(patientIn(HOME), doctor, null);

        // when
        Throwable thrown = whileFirstIsSaving(() -> checkInService.cancelCheckIn(checkInId), () -> registeredTreatment(checkInId, doctor));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(checkInStatus(checkInId)).isEqualTo("CANCELLED");
        assertThat(treatmentsOf(checkInId)).isZero();
    }

    @Test
    @DisplayName("진료 등록이 저장되는 중이면 겹친 접수 취소는 기다렸다가 거절된다")
    void checkInCancellationWaitsForTreatment() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long checkInId = completedCheckIn(patientIn(HOME), doctor, null);

        // when
        Throwable thrown = whileFirstIsSaving(() -> registeredTreatment(checkInId, doctor), () -> checkInService.cancelCheckIn(checkInId));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage("진료 기록이 있어 접수를 취소할 수 없습니다.");
        assertThat(checkInStatus(checkInId)).isEqualTo("COMPLETED");
        assertThat(treatmentsOf(checkInId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("접수 취소와 진료 시작을 동시에 스무 번 보내도 둘 다 성공하지 않는다")
    void checkInCancellationAndTreatmentStartNeverBothSucceed() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        List<Long> checkIns = new java.util.ArrayList<>();
        for (int round = 0; round < 20; round++) {
            checkIns.add(completedCheckIn(patientIn(HOME), doctor, null));
        }

        // when
        List<List<Throwable>> results = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (Long checkInId : checkIns) {
                var start = new java.util.concurrent.CyclicBarrier(2);
                List<Runnable> actions = List.of(
                        () -> checkInService.cancelCheckIn(checkInId),
                        () -> treatmentService.startTreatment(registeredTreatment(checkInId, doctor)));
                var running = actions.stream().map(action -> executor.submit(() -> {
                    enter(HOME);
                    try {
                        start.await(20, java.util.concurrent.TimeUnit.SECONDS);
                        return catchThrowable(action::run);
                    } finally {
                        TenantContext.clear();
                    }
                })).toList();
                List<Throwable> result = new java.util.ArrayList<>();
                for (var each : running) {
                    result.add(each.get(30, java.util.concurrent.TimeUnit.SECONDS));
                }
                results.add(result);
            }
        }

        // then
        for (int round = 0; round < 20; round++) {
            boolean cancelled = "CANCELLED".equals(checkInStatus(checkIns.get(round)));
            assertThat(treatmentsOf(checkIns.get(round))).isEqualTo(cancelled ? 0L : 1L);
            assertThat(results.get(round)).filteredOn(java.util.Objects::nonNull)
                    .singleElement().isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        }
    }

    @Test
    @DisplayName("진료 중이거나 완료됐으면 예약을 취소하지 않고 접수를 먼저 취소하라고도 하지 않는다")
    void reservationWithStartedTreatmentIsNotCancelled() {
        // given
        Long doctor = doctorIn(HOME);
        Long treating = patientIn(HOME);
        Long treated = patientIn(HOME);
        Long inProgress = storedReservation(treating, doctor, HOME, "CONFIRMED", todayAt(0));
        Long done = storedReservation(treated, doctor, HOME, "CONFIRMED", todayAt(10));
        Long running = startedTreatment(treating, doctor, inProgress);
        completeTreatment(startedTreatment(treated, doctor, done));
        Throwable completedReservation = cancel(done);
        jdbc().update("UPDATE reservation SET reservation_status = 'CONFIRMED' WHERE reservation_id = ?", done);

        // when
        List<Throwable> thrown = java.util.Arrays.asList(completedReservation, cancel(inProgress), cancelByUpdate(inProgress),
                cancel(done), cancelByUpdate(done));

        // then
        assertThat(thrown).allSatisfy(each -> assertThat(each).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class)
                .hasMessageContaining("예약").hasMessageNotContaining("접수"));
        assertThat(List.of(status(inProgress), status(done))).containsOnly("CONFIRMED");
        assertThat(treatmentStatus(running)).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("같은 환자의 같은 날 접수라도 예약 번호가 없거나 다르면 예약 취소를 막지 않는다")
    void unlinkedCheckInDoesNotBlockCancellation() {
        // given
        Long doctor = doctorIn(HOME);
        Long withoutNumber = patientIn(HOME);
        Long withOtherNumber = patientIn(HOME);
        checkInService.createCheckIn(withoutNumber, doctor, departmentOf(doctor));
        Long first = storedReservation(withoutNumber, doctor, HOME, "CONFIRMED", todayAt(0));
        Long chosen = storedReservation(withOtherNumber, doctor, HOME, "CONFIRMED", todayAt(10));
        Long second = storedReservation(withOtherNumber, doctor, HOME, "CONFIRMED", todayAt(20));
        startedTreatment(withOtherNumber, doctor, chosen);

        // when
        List<Throwable> thrown = java.util.Arrays.asList(cancel(first), cancel(second));

        // then
        assertThat(thrown).containsOnlyNulls();
        assertThat(List.of(status(first), status(second))).containsOnly("CANCELLED");
        assertThat(status(chosen)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("접수가 먼저 들어와 저장되는 중이면 겹친 예약 취소는 기다렸다가 거절된다")
    void cancellationWaitsForCheckInInProgress() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long patientNo = patientIn(HOME);
        Long department = departmentOf(doctor);
        Long reservationId = storedReservation(patientNo, doctor, HOME, "CONFIRMED", todayAt(0));

        // when
        Throwable thrown;
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var running = transactionTemplate.execute(transaction -> {
                checkInService.createCheckIn(patientNo, doctor, department, reservationId);
                var cancelling = executor.submit(() -> {
                    enter(HOME);
                    try {
                        return cancel(reservationId);
                    } finally {
                        TenantContext.clear();
                    }
                });
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException exception) {
                    throw new IllegalStateException(exception);
                }
                assertThat(cancelling.isDone()).as("저장 중인 접수를 기다려야 한다").isFalse();
                return cancelling;
            });
            thrown = running.get(20, java.util.concurrent.TimeUnit.SECONDS);
        }

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class).hasMessage(CANCEL_CHECK_IN_FIRST);
        assertThat(status(reservationId)).isEqualTo("CONFIRMED");
        assertThat(activeCheckIns(reservationId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("접수 등록과 예약 취소를 동시에 스무 번 보내도 취소된 예약에 유효한 접수가 남지 않는다")
    void concurrentCheckInAndCancellationNeverLeaveValidCheckInOnCancelledReservation() throws Exception {
        // given
        Long doctor = doctorIn(HOME);
        Long department = departmentOf(doctor);
        List<Long> reservations = new java.util.ArrayList<>();
        List<Long> patients = new java.util.ArrayList<>();
        for (int round = 0; round < 20; round++) {
            patients.add(patientIn(HOME));
            reservations.add(storedReservation(patients.get(round), doctor, HOME, "CONFIRMED", todayAt(round)));
        }

        // when
        List<List<Throwable>> results = new java.util.ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 20; round++) {
                Long reservationId = reservations.get(round);
                Long patientNo = patients.get(round);
                var start = new java.util.concurrent.CyclicBarrier(2);
                List<Runnable> actions = List.of(
                        () -> checkInService.createCheckIn(patientNo, doctor, department, reservationId),
                        () -> reservationService.cancelReservation(reservationId, "일정 변경"));
                var running = actions.stream().map(action -> executor.submit(() -> {
                    enter(HOME);
                    try {
                        start.await(20, java.util.concurrent.TimeUnit.SECONDS);
                        return catchThrowable(action::run);
                    } finally {
                        TenantContext.clear();
                    }
                })).toList();
                List<Throwable> result = new java.util.ArrayList<>();
                for (var each : running) {
                    result.add(each.get(30, java.util.concurrent.TimeUnit.SECONDS));
                }
                results.add(result);
            }
        }

        // then
        for (int round = 0; round < 20; round++) {
            boolean cancelled = "CANCELLED".equals(status(reservations.get(round)));
            assertThat(activeCheckIns(reservations.get(round))).isEqualTo(cancelled ? 0L : 1L);
            assertThat(results.get(round)).filteredOn(java.util.Objects::nonNull)
                    .singleElement().isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        }
    }
}
