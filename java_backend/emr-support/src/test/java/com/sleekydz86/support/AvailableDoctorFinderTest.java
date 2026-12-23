package com.sleekydz86.support;

import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.service.AvailableDoctorFinder;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.service.ShiftFinder;
import com.sleekydz86.support.attendance.type.AttendanceType;
import com.sleekydz86.support.attendance.valueobject.AttendanceTime;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.recess.repository.RecessRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AvailableDoctorFinderTest {

    private final StaffStatusService statuses = mock(StaffStatusService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RecessRepository recesses = mock(RecessRepository.class);
    private final ShiftFinder shifts = mock(ShiftFinder.class);
    private final AvailableDoctorFinder finder = new AvailableDoctorFinder(statuses, users, recesses, shifts);


    private UserEntity user(Long id, RoleType role, Long departmentId) {
        DepartmentEntity department = mock(DepartmentEntity.class);
        when(department.getId()).thenReturn(departmentId);
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(id);
        when(user.getRole()).thenReturn(role);
        when(user.getDepartment()).thenReturn(department);
        return user;
    }

    private StaffStatusResponse status(Long id, boolean available) {
        return new StaffStatusResponse(id, "직원", "DOCTOR", null, "WORKING", "근무 중", available, null, null);
    }

    @Test
    @DisplayName("근무 중이고 같은 진료과인 의사만 고른다")
    void onlyAvailableDoctorsOfDepartment() {
        // given
        List<StaffStatusResponse> today = List.of(status(1L, true), status(2L, false), status(3L, true), status(4L, true));
        List<UserEntity> active = List.of(user(1L, RoleType.DOCTOR, 5L), user(2L, RoleType.DOCTOR, 5L),
                user(3L, RoleType.NURSE, 5L), user(4L, RoleType.DOCTOR, 6L));
        when(statuses.getTodayStatusesOf("T001", null)).thenReturn(today);
        when(users.findActiveByInstitution("T001")).thenReturn(active);

        // when
        List<Long> found = finder.availableDoctorIds("T001", 5L);

        // then
        assertThat(found).containsExactly(1L);
    }

    private WorkShift shift(AttendanceType type, LocalDateTime started, LocalDateTime plannedEnd) {
        AttendanceEntity checkIn = AttendanceEntity.builder().attendanceType(AttendanceType.CHECK_IN)
                .attendanceTime(AttendanceTime.of(started)).endTime(plannedEnd).build();
        AttendanceEntity last = type == AttendanceType.CHECK_IN ? checkIn : AttendanceEntity.builder().attendanceType(type)
                .attendanceTime(AttendanceTime.of(started.plusMinutes(10))).build();
        return new WorkShift(last, checkIn);
    }

    @Test
    @DisplayName("예약한 의사는 근무 중이고 병원에 있을 때만 담당의가 된다")
    void reservedDoctorMustBeOnDuty() {
        // given
        LocalDateTime started = LocalDateTime.now().minusHours(2);
        LocalDateTime end = started.plusHours(9);
        when(shifts.find(1L, "T001")).thenReturn(
                shift(AttendanceType.CHECK_IN, started, end), shift(AttendanceType.MEAL, started, end),
                shift(AttendanceType.CHECK_OUT, started, end), shift(AttendanceType.CHECK_IN, started, started.plusHours(1)),
                shift(AttendanceType.EDUCATION, started, end), shift(AttendanceType.FIELD_WORK, started, end),
                new WorkShift(null, null), shift(AttendanceType.CHECK_IN, started, end));

        // when
        List<Boolean> found = new java.util.ArrayList<>();
        for (int index = 0; index < 7; index++) {
            found.add(finder.isOnDuty("T001", 1L));
        }
        when(shifts.workingElsewhere(eq(1L), eq("T001"), any())).thenReturn(true);
        boolean elsewhere = finder.isOnDuty("T001", 1L);
        when(shifts.workingElsewhere(eq(1L), eq("T001"), any())).thenReturn(false);
        when(recesses.findUserIdsInRecess(eq("T001"), any())).thenReturn(List.of(1L));
        boolean inRecess = finder.isOnDuty("T001", 1L);

        // then
        assertThat(found).containsExactly(true, true, false, false, false, false, false);
        assertThat(elsewhere).isFalse();
        assertThat(inRecess).isFalse();
    }

    @Test
    @DisplayName("다른 병원에서도 근무 중으로 남은 의사는 고르지 않는다")
    void skipsDoctorWorkingElsewhere() {
        // given
        List<StaffStatusResponse> today = List.of(status(1L, true), status(2L, true));
        List<UserEntity> active = List.of(user(1L, RoleType.DOCTOR, 5L), user(2L, RoleType.DOCTOR, 5L));
        when(statuses.getTodayStatusesOf("T001", null)).thenReturn(today);
        when(users.findActiveByInstitution("T001")).thenReturn(active);
        when(shifts.workingElsewhere(eq(1L), eq("T001"), any())).thenReturn(true);

        // when
        List<Long> found = finder.availableDoctorIds("T001", 5L);

        // then
        assertThat(found).containsExactly(2L);
    }

    @Test
    @DisplayName("근무 중이어도 지금 휴진인 의사는 고르지 않는다")
    void skipsDoctorInRecess() {
        // given
        List<StaffStatusResponse> today = List.of(status(1L, true), status(2L, true));
        List<UserEntity> active = List.of(user(1L, RoleType.DOCTOR, 5L), user(2L, RoleType.DOCTOR, 5L));
        when(statuses.getTodayStatusesOf("T001", null)).thenReturn(today);
        when(users.findActiveByInstitution("T001")).thenReturn(active);
        when(recesses.findUserIdsInRecess(eq("T001"), any())).thenReturn(List.of(1L));

        // when
        List<Long> found = finder.availableDoctorIds("T001", 5L);

        // then
        assertThat(found).containsExactly(2L);
    }
}
