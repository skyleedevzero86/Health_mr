package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.emrclinical.checkin.service.AssignmentService;
import com.sleekydz86.emrclinical.reservation.dto.ReservationCreateRequest;
import com.sleekydz86.emrclinical.reservation.dto.ReservationUpdateRequest;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentUpdateRequest;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.support.doctortreatment.dto.DoctorTreatmentRegisterRequest;
import com.sleekydz86.support.doctortreatment.service.DoctorTreatmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class SuspendedDoctorMySqlTest extends ConsistencyMySqlTestSupport {

    enum Path { RESERVATION, MOVE, CHECK_IN, TREATMENT, TREATMENT_DOCTOR, REASSIGN, SCHEDULE }

    @Autowired
    private AccountSuspensionService suspensionService;
    @Autowired
    private ReservationService reservationService;
    @Autowired
    private AssignmentService assignmentService;
    @Autowired
    private DoctorTreatmentService doctorTreatmentService;

    private Long admin;
    private Long desk;
    private Long target;
    private Long other;
    private Long department;

    @BeforeEach
    void prepare() {
        department = jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class);
        admin = staff("chief", "ADMIN");
        desk = staff("desk-choi", "STAFF");
        target = staff("doctor-seo", "DOCTOR");
        other = doctor();
        join(desk, HOME, true);
        join(target, HOME, true);
        present(target, HOME);
        present(other, HOME);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Path.class)
    @DisplayName("정지된 의사는 새 예약과 시각 변경과 접수와 진료 등록과 담당의 변경과 재배정과 진료 시간의 담당의가 될 수 없다")
    void suspendedDoctorIsRefused(Path path) {
        // given
        Runnable request = request(path);
        suspend(target);
        List<Map<String, Object>> before = records();

        // when
        Throwable refused = catchThrowable(() -> inHome(request));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(records()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Path.class)
    @DisplayName("의사를 정지하는 중에 들어온 요청은 기다렸다가 정지된 것을 보고 거절된다")
    void requestWaitsForSuspension(Path path) throws Exception {
        // given
        Runnable request = request(path);
        List<Map<String, Object>> before = records();

        // when
        Throwable refused = whileOpen(() -> suspend(target), request);

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(records()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Path.class)
    @DisplayName("요청이 먼저 저장되는 중이면 정지는 기다렸다가 끝나고 저장된 기록은 그대로 남는다")
    void suspensionWaitsForRequest(Path path) throws Exception {
        // given
        Runnable request = request(path);
        List<Map<String, Object>> before = records();

        // when
        Throwable refused = whileOpen(request, () -> suspend(target));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(accountStatus()).isEqualTo("SUSPENDED");
        assertThat(records()).isNotEqualTo(before);
        assertThat(responsibleRows(target)).isPositive();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Path.class)
    @DisplayName("한 병원에서만 정지하면 그 병원의 요청만 거절되고 정지를 푼 뒤에는 다시 받는다")
    void restoredDoctorIsAccepted(Path path) {
        // given
        join(target, OTHER, false);
        Runnable request = request(path);
        suspend(target);

        // when
        Throwable refused = catchThrowable(() -> inHome(request));
        String status = accountStatus();
        asAdmin();
        suspensionService.restore(admin, target, null);
        Throwable accepted = catchThrowable(() -> inHome(request));

        // then
        assertThat(refused).isInstanceOfAny(BusinessException.class, NotFoundException.class);
        assertThat(status).isEqualTo("ACTIVE");
        assertThat(accepted).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Path.class)
    @DisplayName("한 병원에서만 정지하는 중에 들어온 요청도 기다렸다가 거절된다")
    void requestWaitsForInstitutionSuspension(Path path) throws Exception {
        // given
        join(target, OTHER, false);
        Runnable request = request(path);
        List<Map<String, Object>> before = records();

        // when
        Throwable refused = whileOpen(() -> suspend(target), request);

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isInstanceOfAny(BusinessException.class, NotFoundException.class);
        assertThat(accountStatus()).isEqualTo("ACTIVE");
        assertThat(records()).isEqualTo(before);
    }

    @Test
    @DisplayName("한 병원에서 정지된 의사도 소속이 남은 다른 병원에서는 예약과 접수를 받는다")
    void otherInstitutionStillAccepts() {
        // given
        join(target, OTHER, false);
        suspend(target);
        enter(OTHER);
        Long first = patient();
        Long second = patient();

        // when
        reservationService.createReservation(booking(first, target), null);
        checkInService.createCheckIn(second, target, department);

        // then
        assertThat(responsibleRows(target)).isEqualTo(2);
    }

    @Test
    @DisplayName("다른 병원에만 소속된 의사는 예약과 접수의 담당의로 고를 수 없다")
    void foreignDoctorIsRefused() {
        // given
        Long foreign = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, "doctor-" + OTHER);
        Long patientNo = patient();
        List<Map<String, Object>> before = records();

        // when
        Throwable booked = catchThrowable(() -> reservationService.createReservation(booking(patientNo, foreign), desk));
        Throwable received = catchThrowable(() -> checkInService.createCheckIn(patientNo, foreign, department));

        // then
        assertThat(booked).isInstanceOf(NotFoundException.class);
        assertThat(received).isInstanceOf(NotFoundException.class);
        assertThat(records()).isEqualTo(before);
    }

    @Test
    @DisplayName("담당의를 비운 접수에 자동으로 고른 의사가 그사이 정지되면 배정 대기로 남는다")
    void automaticChoiceFallsBackToWaiting() throws Exception {
        // given
        Long patientNo = patient();

        // when
        Throwable refused = whileOpen(() -> suspend(target),
                () -> checkInService.createCheckIn(patientNo, target, department, null, true));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(jdbc.queryForList("SELECT user_id FROM check_in WHERE patient_no = ?", Long.class, patientNo))
                .containsExactly((Long) null);
    }

    @Test
    @DisplayName("정지된 의사의 기존 예약은 그대로 두고 완료하면 접수는 담당의 없이 만들어진다")
    void existingReservationIsKept() {
        // given
        Long patientNo = patient();
        Long reservationId = reservationService.createReservation(booking(patientNo, target), desk).getReservationId();
        reservationService.confirmReservation(reservationId);
        suspend(target);
        enter(HOME);

        // when
        reservationService.completeReservation(reservationId);

        // then
        assertThat(jdbc.queryForObject("SELECT user_id FROM reservation WHERE reservation_id = ?", Long.class, reservationId))
                .isEqualTo(target);
        assertThat(jdbc.queryForList("SELECT user_id FROM check_in WHERE patient_no = ?", Long.class, patientNo))
                .containsExactly((Long) null);
    }

    @Test
    @DisplayName("정지된 의사의 기존 예약은 취소하고 다른 의사로 다시 예약할 수 있다")
    void existingReservationCanBeReplaced() {
        // given
        Long patientNo = patient();
        Long reservationId = reservationService.createReservation(booking(patientNo, target), desk).getReservationId();
        suspend(target);
        enter(HOME);

        // when
        reservationService.cancelReservation(reservationId, "담당의 변경");
        reservationService.createReservation(booking(patientNo, other), desk);

        // then
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', user_id, reservation_status) FROM reservation ORDER BY reservation_id",
                String.class)).containsExactly(target + "|CANCELLED", other + "|PENDING");
    }

    @Test
    @DisplayName("예약을 완료하는 중에 담당의가 정지되면 기다렸다가 담당의 없는 접수를 만든다")
    void completionWaitsForSuspension() throws Exception {
        // given
        Long patientNo = patient();
        Long reservationId = reservationService.createReservation(booking(patientNo, target), desk).getReservationId();
        reservationService.confirmReservation(reservationId);

        // when
        Throwable refused = whileOpen(() -> suspend(target), () -> reservationService.completeReservation(reservationId));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(jdbc.queryForList("SELECT user_id FROM check_in WHERE patient_no = ?", Long.class, patientNo))
                .containsExactly((Long) null);
    }

    @Test
    @DisplayName("이 병원에서만 정지된 의사의 예약은 완료되지 않고 예약과 접수가 그대로다")
    void institutionSuspensionKeepsReservation() {
        // given
        join(target, OTHER, false);
        Long reservationId = reservationService.createReservation(booking(patient(), target), desk).getReservationId();
        reservationService.confirmReservation(reservationId);
        suspend(target);
        enter(HOME);
        List<Map<String, Object>> before = records();

        // when
        Throwable refused = catchThrowable(() -> reservationService.completeReservation(reservationId));

        // then
        assertThat(refused).isInstanceOf(NotFoundException.class);
        assertThat(records()).isEqualTo(before);
    }

    @Test
    @DisplayName("원무가 담당의를 고르지 않은 예약은 지금처럼 등록되고 그 원무가 정지된 뒤에도 시각을 바꿀 수 있다")
    void reservationWithoutDoctorIsKept() {
        // given
        ReservationCreateRequest request = booking(patient(), null);
        ReservationUpdateRequest change = new ReservationUpdateRequest();
        LocalDateTime moved = later().plusDays(2);
        change.setNewReservationDate(moved);

        // when
        Long reservationId = reservationService.createReservation(request, desk).getReservationId();
        suspend(desk);
        enter(HOME);
        reservationService.updateReservation(reservationId, change);

        // then
        assertThat(responsibleRows(desk)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reservation_datetime FROM reservation", LocalDateTime.class))
                .isEqualTo(moved);
    }

    @Test
    @DisplayName("승인 대기 중인 의사도 예약과 접수의 담당의로 고를 수 없다")
    void waitingDoctorIsRefused() {
        // given
        Long patientNo = patient();
        jdbc.update("UPDATE `user` SET account_status = 'WAITING_APPROVAL' WHERE id = ?", target);

        // when
        Throwable booked = catchThrowable(() -> reservationService.createReservation(booking(patientNo, target), desk));
        Throwable received = catchThrowable(() -> checkInService.createCheckIn(patientNo, target, department));

        // then
        assertThat(booked).isInstanceOf(BusinessException.class);
        assertThat(received).isInstanceOf(BusinessException.class);
        assertThat(records()).isEmpty();
    }

    private Runnable request(Path path) {
        enter(HOME);
        Long patientNo = patient();
        return switch (path) {
            case RESERVATION -> () -> reservationService.createReservation(booking(patientNo, target), desk);
            case MOVE -> {
                Long reservationId = reservationService.createReservation(booking(patientNo, target), desk).getReservationId();
                ReservationUpdateRequest change = new ReservationUpdateRequest();
                change.setNewReservationDate(later().plusDays(2));
                yield () -> reservationService.updateReservation(reservationId, change);
            }
            case CHECK_IN -> () -> checkInService.createCheckIn(patientNo, target, department);
            case TREATMENT -> {
                Long checkInId = checkInService.createCheckIn(patientNo, other, department).getCheckInId();
                checkInService.completeCheckIn(checkInId);
                TreatmentCreateRequest create = new TreatmentCreateRequest();
                create.setTreatmentType(TreatmentType.OUTPATIENT);
                create.setDoctorId(target);
                create.setCheckInId(checkInId);
                create.setDepartmentId(department);
                yield () -> treatmentService.createTreatment(create);
            }
            case TREATMENT_DOCTOR -> {
                Long treatmentId = treatment(patientNo);
                TreatmentUpdateRequest change = new TreatmentUpdateRequest();
                change.setDoctorId(target);
                change.setRevisionNo(0);
                change.setHandoverReason("담당의 지정");
                yield () -> treatmentService.updateTreatment(other, treatmentId, change);
            }
            case REASSIGN -> {
                Long checkInId = checkInService.createCheckIn(patientNo, null, department).getCheckInId();
                yield () -> {
                    TenantContext.setAdmin(true);
                    assignmentService.reassign(admin, checkInId, target, "담당의 지정");
                };
            }
            case SCHEDULE -> () -> doctorTreatmentService.registerDoctorTreatment(
                    new DoctorTreatmentRegisterRequest(patientNo, target, later(), later().plusMinutes(30)));
        };
    }

    private void suspend(Long userId) {
        asAdmin();
        suspensionService.suspend(admin, userId, SuspensionReason.LEAVE, null);
    }

    private static void asAdmin() {
        enter(HOME);
        TenantContext.setAdmin(true);
    }

    private static LocalDateTime later() {
        return LocalDateTime.now().plusDays(1).truncatedTo(ChronoUnit.HOURS);
    }

    private static ReservationCreateRequest booking(Long patientNo, Long doctorId) {
        ReservationCreateRequest request = new ReservationCreateRequest();
        request.setPatientNo(patientNo);
        request.setUserId(doctorId);
        request.setReservationDate(later());
        return request;
    }

    private Long staff(String loginId, String role) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                + "VALUES (?, '서지안', 'unusable', ?, 'ACTIVE', ?, ?)", loginId, role, HOME, department);
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private void join(Long userId, String institution, boolean primary) {
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, ? FROM institution WHERE institution_code = ?", userId, primary, institution);
    }

    private void present(Long userId, String institution) {
        LocalDateTime at = LocalDateTime.now().minusMinutes(5);
        jdbc.update("INSERT INTO attendance (user_id, intt_cd, attendance_type, attendance_time, end_time) VALUES (?, ?, 'CHECK_IN', ?, ?)",
                userId, institution, at, at.plusHours(9));
    }

    private String accountStatus() {
        return jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, target);
    }

    private List<Map<String, Object>> records() {
        return jdbc.queryForList("SELECT 'reservation' AS kind, reservation_id AS no, user_id AS doctor, reservation_status AS state, "
                + "reservation_datetime AS at FROM reservation "
                + "UNION ALL SELECT 'check_in', check_in_id, user_id, check_in_status, check_in_date FROM check_in "
                + "UNION ALL SELECT 'treatment', treatment_id, treatment_doc, treatment_status, treatment_date FROM treatments "
                + "UNION ALL SELECT 'schedule', doctor_treatment_id, user_id, '', doctor_treatment_starttime FROM doctor_treatment "
                + "ORDER BY kind, no");
    }

    private long responsibleRows(Long doctorId) {
        return records().stream().filter(row -> doctorId.equals(row.get("doctor"))).count();
    }
}
