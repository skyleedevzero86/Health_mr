package com.sleekydz86.support.attendance;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.domain.service.AttendanceDomainService;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.type.AttendanceType;
import com.sleekydz86.support.attendance.valueobject.AttendanceTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AttendanceTransitionTest {

    private final LocalDateTime now = LocalDateTime.of(2026, 12, 23, 14, 0);
    private final AttendanceDomainService service = new AttendanceDomainService();

    private AttendanceEntity record(AttendanceType type, LocalDateTime time, LocalDateTime end) {
        return AttendanceEntity.builder().attendanceType(type).attendanceTime(AttendanceTime.of(time)).endTime(end).build();
    }

    private WorkShift shift(AttendanceEntity last) {
        return new WorkShift(last, record(AttendanceType.CHECK_IN, now.minusHours(2), null));
    }

    @ParameterizedTest
    @EnumSource(value = AttendanceType.class, names = "CHECK_IN", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("출근하지 않았거나 이미 퇴근했으면 출근 말고는 등록할 수 없다")
    void onlyCheckInIsAllowedOffDuty(AttendanceType next) {
        // given
        AttendanceEntity left = record(AttendanceType.CHECK_OUT, now.minusHours(1), now.minusHours(1));

        // when
        BusinessException first = assertThrows(BusinessException.class, () -> service.requireTransition(new WorkShift(null, null), next, now));
        BusinessException afterLeft = assertThrows(BusinessException.class, () -> service.requireTransition(new WorkShift(left, null), next, now));

        // then
        assertEquals("출근한 뒤에 등록할 수 있습니다.", first.getMessage());
        assertEquals("출근한 뒤에 등록할 수 있습니다.", afterLeft.getMessage());
    }

    @ParameterizedTest
    @EnumSource(value = AttendanceType.class, names = "CHECK_OUT", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("퇴근 말고 어떤 상태에서도 퇴근할 수 있고 다시 출근할 수는 없다")
    void anyDutyStateCanCheckOut(AttendanceType current) {
        // given
        AttendanceEntity last = record(current, now.minusHours(1), null);

        // when
        BusinessException again = assertThrows(BusinessException.class,
                () -> service.requireTransition(shift(last), AttendanceType.CHECK_IN, now));

        // then
        assertEquals("이미 출근한 상태입니다.", again.getMessage());
        assertDoesNotThrow(() -> service.requireTransition(shift(last), AttendanceType.CHECK_OUT, now));
    }

    @Test
    @DisplayName("퇴근을 빠뜨린 직원은 새로 출근하거나 늦게 퇴근할 수 있지만 다른 상태는 등록할 수 없다")
    void forgottenCheckOutDoesNotBlockNextCheckIn() {
        // given
        AttendanceEntity old = record(AttendanceType.CHECK_IN, now.minusDays(2), null);

        // when
        BusinessException education = assertThrows(BusinessException.class,
                () -> service.requireTransition(new WorkShift(old, old), AttendanceType.EDUCATION, now));

        // then
        assertEquals("근무 중인지 확인할 수 없습니다. 퇴근을 등록하거나 근무 종료 예정 시각을 입력해 주세요.", education.getMessage());
        assertDoesNotThrow(() -> service.requireTransition(new WorkShift(old, old), AttendanceType.CHECK_IN, now));
        assertDoesNotThrow(() -> service.requireTransition(new WorkShift(old, old), AttendanceType.CHECK_OUT, now));
    }

    @Test
    @DisplayName("자정을 넘긴 근무는 종료 예정 시각까지 다른 근태를 받고 다시 출근은 막으며 지나면 새 출근을 받는다")
    void nightShiftTransitionsFollowPlannedEnd() {
        // given
        LocalDateTime end = LocalDateTime.of(2026, 12, 24, 6, 0);
        AttendanceEntity night = record(AttendanceType.CHECK_IN, LocalDateTime.of(2026, 12, 23, 22, 0), end);
        WorkShift shift = new WorkShift(night, night);

        // when
        BusinessException again = assertThrows(BusinessException.class,
                () -> service.requireTransition(shift, AttendanceType.CHECK_IN, end.minusHours(3)));
        assertThrows(BusinessException.class, () -> service.requireTransition(shift, AttendanceType.MEAL, end.plusMinutes(1)));

        // then
        assertEquals("이미 출근한 상태입니다.", again.getMessage());
        assertDoesNotThrow(() -> service.requireTransition(shift, AttendanceType.MEAL, end.minusHours(3)));
        assertDoesNotThrow(() -> service.requireTransition(shift, AttendanceType.CHECK_OUT, end.plusHours(1)));
        assertDoesNotThrow(() -> service.requireTransition(shift, AttendanceType.CHECK_IN, end.plusHours(1)));
    }

    @Test
    @DisplayName("마지막 기록보다 이른 시각으로 끼워 넣을 수 없다")
    void rejectsEarlierTime() {
        // given
        AttendanceEntity last = record(AttendanceType.CHECK_IN, now, null);

        // when
        BusinessException thrown = assertThrows(BusinessException.class,
                () -> service.requireTransition(shift(last), AttendanceType.MEAL, now.minusMinutes(1)));

        // then
        assertEquals("이미 등록한 근태보다 이른 시각으로는 등록할 수 없습니다.", thrown.getMessage());
    }

    @Test
    @DisplayName("앞으로의 시각은 거절하고 단말 시계 차이 오 분까지는 받는다")
    void rejectsFutureTime() {
        // given
        LocalDateTime allowed = now.plusMinutes(5);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.requireRecordableTime(AttendanceType.MEAL, now.plusMinutes(6), now));

        // then
        assertEquals("앞으로의 시각으로는 근태를 등록할 수 없습니다.", thrown.getMessage());
        assertDoesNotThrow(() -> service.requireRecordableTime(AttendanceType.CHECK_IN, allowed, now));
    }

    @Test
    @DisplayName("출근은 지난 시각으로 등록할 수 없고 단말 시계 차이 오 분까지만 받는다")
    void checkInMustBeCurrentTime() {
        // given
        LocalDateTime allowed = now.minusMinutes(5);

        // when
        BusinessException thrown = assertThrows(BusinessException.class,
                () -> service.requireRecordableTime(AttendanceType.CHECK_IN, now.minusMinutes(6), now));

        // then
        assertEquals("출근은 지금 시각으로만 등록할 수 있습니다.", thrown.getMessage());
        assertDoesNotThrow(() -> service.requireRecordableTime(AttendanceType.CHECK_IN, allowed, now));
        assertDoesNotThrow(() -> service.requireRecordableTime(AttendanceType.CHECK_OUT, now.minusHours(3), now));
    }

    @Test
    @DisplayName("근무 시간은 직원마다 출근부터 실제 퇴근까지만 세고 퇴근을 빠뜨린 근무는 세지 않는다")
    void workedMinutesUseActualCheckOut() {
        // given
        LocalDateTime night = LocalDateTime.of(2026, 12, 22, 22, 0);
        List<AttendanceEntity> records = List.of(
                owned(1L, 1L, AttendanceType.CHECK_IN, night, night.plusHours(9)),
                owned(2L, 2L, AttendanceType.CHECK_IN, night.plusMinutes(30), night.plusHours(9)),
                owned(3L, 1L, AttendanceType.CHECK_OUT, night.plusHours(3), null),
                owned(4L, 3L, AttendanceType.CHECK_OUT, night.plusHours(3), null),
                owned(5L, 2L, AttendanceType.CHECK_IN, night.plusHours(24), night.plusHours(33)),
                owned(6L, 2L, AttendanceType.CHECK_OUT, night.plusHours(26), null));

        // when
        long minutes = WorkShift.workedMinutes(records, night.plusDays(2));
        long firstNight = WorkShift.workedMinutes(records, night.plusHours(1));
        long nextDay = WorkShift.workedMinutes(records.subList(2, 6), night.plusHours(25));

        // then
        assertEquals(300, minutes);
        assertEquals(180, firstNight);
        assertEquals(120, nextDay);
    }

    private AttendanceEntity owned(Long id, Long userId, AttendanceType type, LocalDateTime time, LocalDateTime end) {
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(userId);
        return AttendanceEntity.builder().attendanceId(id).userEntity(user).attendanceType(type)
                .attendanceTime(AttendanceTime.of(time)).endTime(end).build();
    }

    @Test
    @DisplayName("다음 상태로 넘어가면 이전 상태를 끝내되 이미 끝난 시각과 출근 기록은 바꾸지 않는다")
    void closesPreviousStateOnly() {
        // given
        AttendanceEntity open = record(AttendanceType.EDUCATION, now.minusHours(2), null);
        AttendanceEntity planned = record(AttendanceType.FIELD_WORK, now.minusHours(2), now.plusHours(1));
        AttendanceEntity ended = record(AttendanceType.MEAL, now.minusHours(2), now.minusHours(1));
        AttendanceEntity checkIn = record(AttendanceType.CHECK_IN, now.minusHours(3), null);

        // when
        service.closePrevious(open, now);
        service.closePrevious(planned, now);
        service.closePrevious(ended, now);
        service.closePrevious(checkIn, now);

        // then
        assertEquals(now, open.getEndTime());
        assertEquals(now, planned.getEndTime());
        assertEquals(now.minusHours(1), ended.getEndTime());
        assertNull(checkIn.getEndTime());
    }
}
