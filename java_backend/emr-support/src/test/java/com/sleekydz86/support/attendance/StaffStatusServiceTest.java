package com.sleekydz86.support.attendance;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.service.StaffAvailability;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.attendance.type.AttendanceType;
import com.sleekydz86.support.attendance.valueobject.AttendanceTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StaffStatusServiceTest {

    private final LocalDateTime now = LocalDateTime.of(2026, 12, 21, 14, 0);
    private UserRepository userRepository;
    private AttendanceRepository attendanceRepository;
    private TreatmentRepository treatmentRepository;
    private StaffStatusService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        attendanceRepository = mock(AttendanceRepository.class);
        treatmentRepository = mock(TreatmentRepository.class);
        service = new StaffStatusService(userRepository, attendanceRepository, treatmentRepository);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("H001"));
        TenantContext.setTenantId("H001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private UserEntity user(long id, String name) {
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(id);
        when(user.getName()).thenReturn(name);
        when(user.getRole()).thenReturn(RoleType.NURSE);
        DepartmentEntity department = mock(DepartmentEntity.class);
        when(department.getName()).thenReturn("내과");
        when(user.getDepartment()).thenReturn(department);
        return user;
    }

    private AttendanceEntity record(UserEntity user, AttendanceType type, LocalDateTime time, LocalDateTime end, String location, String remarks) {
        AttendanceEntity attendance = mock(AttendanceEntity.class);
        when(attendance.getUserEntity()).thenReturn(user);
        when(attendance.getAttendanceType()).thenReturn(type);
        when(attendance.getAttendanceTime()).thenReturn(AttendanceTime.of(time));
        when(attendance.getEndTime()).thenReturn(end);
        when(attendance.getLocation()).thenReturn(location);
        when(attendance.getRemarks()).thenReturn(remarks);
        return attendance;
    }

    private WorkShift shift(AttendanceEntity last) {
        return new WorkShift(last, record(last.getUserEntity(), AttendanceType.CHECK_IN, now.minusHours(2), null, null, null));
    }

    private AttendanceEntity onDuty(UserEntity user) {
        LocalDateTime current = LocalDateTime.now();
        return record(user, AttendanceType.CHECK_IN, current.minusHours(4), current.plusHours(4), null, null);
    }

    private void stubShifts(List<AttendanceEntity> last, List<AttendanceEntity> checkIns) {
        when(attendanceRepository.findLatestByInstitution("H001", null)).thenReturn(last);
        when(attendanceRepository.findLatestByInstitution("H001", AttendanceType.CHECK_IN)).thenReturn(checkIns);
    }

    private void inProgress(Long doctorId, LocalDateTime date) {
        TreatmentRepository.InProgressDoctor doctor = mock(TreatmentRepository.InProgressDoctor.class);
        when(doctor.getDoctorId()).thenReturn(doctorId);
        when(doctor.getLatestDate()).thenReturn(date);
        when(treatmentRepository.findInProgressDoctors(anyString(), any())).thenReturn(List.of(doctor));
    }

    @Test
    @DisplayName("밤에 출근해 자정을 넘겨도 종료 예정 시각까지 근무 중이고 예정 시각이 없으면 출근 아홉 시간 뒤부터 확인 필요다")
    void nightShiftStaysWorkingUntilPlannedEnd() {
        // given
        UserEntity u = user(1, "가");
        LocalDateTime start = LocalDateTime.of(2026, 12, 21, 22, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 22, 6, 0);
        AttendanceEntity planned = record(u, AttendanceType.CHECK_IN, start, end, null, null);
        AttendanceEntity unknown = record(u, AttendanceType.CHECK_IN, start, null, null, null);
        AttendanceEntity meal = record(u, AttendanceType.MEAL, start.plusHours(3), null, null, null);

        // when
        StaffAvailability beforeMidnight = StaffAvailability.from(new WorkShift(planned, planned), LocalDateTime.of(2026, 12, 21, 23, 59));
        StaffAvailability afterMidnight = StaffAvailability.from(new WorkShift(planned, planned), LocalDateTime.of(2026, 12, 22, 0, 1));
        StaffAvailability atEnd = StaffAvailability.from(new WorkShift(planned, planned), end);
        StaffAvailability overdue = StaffAvailability.from(new WorkShift(planned, planned), end.plusMinutes(1));
        StaffAvailability eating = StaffAvailability.from(new WorkShift(meal, planned), start.plusHours(3));
        StaffAvailability overdueMeal = StaffAvailability.from(new WorkShift(meal, planned), end.plusMinutes(1));
        StaffAvailability withinStandard = StaffAvailability.from(new WorkShift(unknown, unknown), start.plusHours(9));
        StaffAvailability overStandard = StaffAvailability.from(new WorkShift(unknown, unknown), start.plusHours(9).plusMinutes(1));

        // then
        assertEquals(StaffAvailability.WORKING, beforeMidnight);
        assertEquals(StaffAvailability.WORKING, afterMidnight);
        assertEquals(StaffAvailability.WORKING, atEnd);
        assertEquals(StaffAvailability.MEAL, eating);
        assertEquals(StaffAvailability.NEEDS_CHECK, overdue);
        assertEquals(StaffAvailability.NEEDS_CHECK, overdueMeal);
        assertEquals(StaffAvailability.WORKING, withinStandard);
        assertEquals(StaffAvailability.NEEDS_CHECK, overStandard);
        assertFalse(StaffAvailability.NEEDS_CHECK.available());
    }

    @Test
    @DisplayName("전날 밤 근무에서 시작한 진료는 자정이 지나도 진료 중이고 지난 근무의 진료는 영향을 주지 않는다")
    void overnightTreatmentKeepsDoctorBusy() {
        // given
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        LocalDateTime current = LocalDateTime.now();
        LocalDateTime yesterday = current.toLocalDate().atStartOfDay().minusHours(2);
        AttendanceEntity night = record(doctor, AttendanceType.CHECK_IN, yesterday, current.plusHours(1), null, null);
        stubShifts(List.of(night), List.of(night));

        // when
        inProgress(1L, yesterday.plusHours(1));
        StaffStatusResponse busy = service.getTodayStatuses(2L).get(0);
        inProgress(1L, yesterday.minusDays(1));
        StaffStatusResponse free = service.getTodayStatuses(2L).get(0);

        // then
        assertEquals("진료 중", busy.statusLabel());
        assertFalse(busy.available());
        assertEquals("근무 중", free.statusLabel());
    }

    @Test
    @DisplayName("기록이 없으면 출근 전이고 업무 가능이 아니다")
    void noRecordMeansNotStartedAndUnavailable() {
        // given
        AttendanceEntity noRecord = null;

        // when
        StaffAvailability availability = StaffAvailability.from(new WorkShift(noRecord, null), now);

        // then
        assertEquals(StaffAvailability.NOT_STARTED, availability);
        assertFalse(StaffAvailability.NOT_STARTED.available());
    }

    @Test
    @DisplayName("마지막 기록 종류에 따라 상태가 정해진다")
    void statusFollowsLatestRecordType() {
        // given
        UserEntity u = user(1, "가");

        // when
        StaffAvailability checkIn = StaffAvailability.from(shift(record(u, AttendanceType.CHECK_IN, now, null, null, null)), now);
        StaffAvailability treatment = StaffAvailability.from(shift(record(u, AttendanceType.TREATMENT, now, null, null, null)), now);
        StaffAvailability checkOut = StaffAvailability.from(shift(record(u, AttendanceType.CHECK_OUT, now, null, null, null)), now);
        StaffAvailability away = StaffAvailability.from(shift(record(u, AttendanceType.AWAY, now, null, null, null)), now);
        StaffAvailability meal = StaffAvailability.from(shift(record(u, AttendanceType.MEAL, now, null, null, null)), now);
        StaffAvailability education = StaffAvailability.from(shift(record(u, AttendanceType.EDUCATION, now, null, null, null)), now);
        StaffAvailability fieldWork = StaffAvailability.from(shift(record(u, AttendanceType.FIELD_WORK, now, null, null, null)), now);

        // then
        assertEquals(StaffAvailability.WORKING, checkIn);
        assertEquals(StaffAvailability.WORKING, treatment);
        assertEquals(StaffAvailability.OFF_DUTY, checkOut);
        assertEquals(StaffAvailability.AWAY, away);
        assertEquals(StaffAvailability.MEAL, meal);
        assertEquals(StaffAvailability.EDUCATION, education);
        assertEquals(StaffAvailability.FIELD_WORK, fieldWork);
    }

    @Test
    @DisplayName("자리비움과 식사가 끝났으면 다시 근무 중이다")
    void returnsToWorkingWhenAwayOrMealHasEnded() {
        // given
        UserEntity u = user(1, "가");

        // when
        StaffAvailability ended = StaffAvailability.from(
                shift(record(u, AttendanceType.MEAL, now.minusHours(1), now.minusMinutes(10), null, null)), now);
        StaffAvailability ongoing = StaffAvailability.from(
                shift(record(u, AttendanceType.MEAL, now.minusMinutes(10), now.plusMinutes(20), null, null)), now);

        // then
        assertEquals(StaffAvailability.WORKING, ended);
        assertEquals(StaffAvailability.MEAL, ongoing);
    }

    @Test
    @DisplayName("같은 기관만 조회하고 본인에게만 상세 사유를 보여준다")
    void queriesSameInstitutionAndShowsDetailOnlyToSelf() {
        // given
        UserEntity me = user(1, "나");
        UserEntity other = user(2, "다");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me, other));
        AttendanceEntity educationRecord = record(me, AttendanceType.EDUCATION, LocalDateTime.now().minusMinutes(5), LocalDateTime.now().plusHours(2), "교육장", "감염관리 교육");
        AttendanceEntity awayRecord = record(other, AttendanceType.AWAY, LocalDateTime.now().minusMinutes(5), null, "병원 밖", "개인 사유");
        stubShifts(List.of(educationRecord, awayRecord), List.of(onDuty(me), onDuty(other)));

        // when
        List<StaffStatusResponse> result = service.getTodayStatuses(1L);

        // then
        verify(attendanceRepository).findLatestByInstitution("H001", null);
        assertEquals("교육 중", result.get(0).statusLabel());
        assertEquals("교육장 감염관리 교육", result.get(0).detail());
        assertEquals("자리 비움", result.get(1).statusLabel());
        assertNull(result.get(1).detail());
        assertNotNull(result.get(0).since());
        assertNull(result.get(1).since());
        assertFalse(result.get(1).available());
        assertEquals("내과", result.get(1).departmentName());
    }

    @Test
    @DisplayName("같은 사람의 기록 여러 개 중 마지막이 현재 상태다")
    void latestRecordAmongManyIsCurrentStatus() {
        // given
        UserEntity me = user(1, "나");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me));
        AttendanceEntity checkIn = record(me, AttendanceType.CHECK_IN, now.minusHours(5), null, null, null);
        AttendanceEntity checkOut = record(me, AttendanceType.CHECK_OUT, now.minusHours(1), null, null, null);
        stubShifts(List.of(checkIn, checkOut), List.of(checkIn));

        // when
        List<StaffStatusResponse> result = service.getTodayStatuses(1L);

        // then
        assertEquals("퇴근", result.get(0).statusLabel());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 조회하지 않는다")
    void forbidsAdminWithoutCurrentInstitutionAndSkipsQuery() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.getTodayStatuses(1L));

        // then
        assertNotNull(thrown);
        verify(userRepository, never()).findActiveByInstitution(anyString());
    }

    @Test
    @DisplayName("진행 중 진료가 있는 의사는 근무 중이어도 진료 중으로 보인다")
    void doctorWithOngoingTreatmentShowsAsInTreatment() {
        // given
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        AttendanceEntity doctorCheckIn = onDuty(doctor);
        stubShifts(List.of(doctorCheckIn), List.of(doctorCheckIn));
        inProgress(1L, LocalDateTime.now());

        // when
        StaffStatusResponse status = service.getTodayStatuses(2L).get(0);

        // then
        assertEquals("진료 중", status.statusLabel());
        assertFalse(status.available());
    }

    @Test
    @DisplayName("출근 전인 의사는 진행 중 진료가 있어도 출근 전으로 보인다")
    void notStartedDoctorIsNotShownAsInTreatment() {
        // given
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        stubShifts(List.of(), List.of());
        inProgress(1L, LocalDateTime.now());

        // when
        StaffStatusResponse status = service.getTodayStatuses(2L).get(0);

        // then
        assertEquals("출근 전", status.statusLabel());
        assertFalse(status.available());
    }

    @Test
    @DisplayName("종료 예정이 지난 근무는 진행 중 진료가 있어도 확인 필요로 보인다")
    void overdueShiftIsNotShownAsInTreatment() {
        // given
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        LocalDateTime current = LocalDateTime.now();
        AttendanceEntity overdue = record(doctor, AttendanceType.CHECK_IN, current.minusHours(10), current.minusHours(1), null, null);
        stubShifts(List.of(overdue), List.of(overdue));
        inProgress(1L, current);

        // when
        StaffStatusResponse status = service.getTodayStatuses(2L).get(0);

        // then
        assertEquals("확인 필요", status.statusLabel());
        assertFalse(status.available());
    }

    @Test
    @DisplayName("퇴근한 직원은 진행 중 진료가 있어도 퇴근으로 보인다")
    void checkedOutStaffShowsAsOffDutyDespiteOngoingTreatment() {
        // given
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        AttendanceEntity doctorCheckOut = record(doctor, AttendanceType.CHECK_OUT, now.minusHours(1), null, null, null);
        stubShifts(List.of(doctorCheckOut), List.of());
        inProgress(1L, LocalDateTime.now());

        // when
        List<StaffStatusResponse> result = service.getTodayStatuses(2L);

        // then
        assertEquals("퇴근", result.get(0).statusLabel());
    }

    @Test
    @DisplayName("진료 조회는 현재 기관으로만 한다")
    void queriesTreatmentsOnlyForCurrentInstitution() {
        // given
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of());

        // when
        service.getTodayStatuses(1L);

        // then
        verify(treatmentRepository).findInProgressDoctors(eq("H001"), any());
    }

    @Test
    @DisplayName("내 상태는 본인 줄만 돌려주고 없으면 404다")
    void myStatusReturnsOwnRowOrNotFound() {
        // given
        UserEntity me = user(1, "나");
        var stub1 = user(2, "다");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me, stub1));

        // when
        long ownUserId = service.getMyStatus(1L).userId();
        com.sleekydz86.core.common.exception.custom.NotFoundException thrown = assertThrows(
                com.sleekydz86.core.common.exception.custom.NotFoundException.class, () -> service.getMyStatus(99L));

        // then
        assertEquals(1L, ownUserId);
        assertNotNull(thrown);
    }
}
