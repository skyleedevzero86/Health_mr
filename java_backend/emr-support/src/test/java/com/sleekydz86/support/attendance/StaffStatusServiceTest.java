package com.sleekydz86.support.attendance;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.repository.AttendanceRepository;
import com.sleekydz86.support.attendance.service.StaffAvailability;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.attendance.type.AttendanceType;
import com.sleekydz86.support.attendance.valueobject.AttendanceTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void 기록이_없으면_출근_전이고_업무_가능이_아니다() {
        assertEquals(StaffAvailability.NOT_STARTED, StaffAvailability.from(null, now));
        assertFalse(StaffAvailability.NOT_STARTED.available());
    }

    @Test
    void 마지막_기록_종류에_따라_상태가_정해진다() {
        UserEntity u = user(1, "가");
        assertEquals(StaffAvailability.WORKING, StaffAvailability.from(record(u, AttendanceType.CHECK_IN, now, null, null, null), now));
        assertEquals(StaffAvailability.OFF_DUTY, StaffAvailability.from(record(u, AttendanceType.CHECK_OUT, now, null, null, null), now));
        assertEquals(StaffAvailability.AWAY, StaffAvailability.from(record(u, AttendanceType.AWAY, now, null, null, null), now));
        assertEquals(StaffAvailability.MEAL, StaffAvailability.from(record(u, AttendanceType.MEAL, now, null, null, null), now));
        assertEquals(StaffAvailability.EDUCATION, StaffAvailability.from(record(u, AttendanceType.EDUCATION, now, null, null, null), now));
        assertEquals(StaffAvailability.FIELD_WORK, StaffAvailability.from(record(u, AttendanceType.FIELD_WORK, now, null, null, null), now));
    }

    @Test
    void 자리비움과_식사가_끝났으면_다시_근무_중이다() {
        UserEntity u = user(1, "가");
        assertEquals(StaffAvailability.WORKING,
                StaffAvailability.from(record(u, AttendanceType.MEAL, now.minusHours(1), now.minusMinutes(10), null, null), now));
        assertEquals(StaffAvailability.MEAL,
                StaffAvailability.from(record(u, AttendanceType.MEAL, now.minusMinutes(10), now.plusMinutes(20), null, null), now));
    }

    @Test
    void 같은_기관만_조회하고_본인에게만_상세_사유를_보여준다() {
        UserEntity me = user(1, "나");
        UserEntity other = user(2, "다");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me, other));
        when(attendanceRepository.findByInstitutionAndPeriod(anyString(), any(), any())).thenReturn(List.of(
                record(me, AttendanceType.EDUCATION, now, now.plusHours(2), "교육장", "감염관리 교육"),
                record(other, AttendanceType.AWAY, now, null, "병원 밖", "개인 사유")));

        List<StaffStatusResponse> result = service.getTodayStatuses(1L);

        verify(attendanceRepository).findByInstitutionAndPeriod(anyString(), any(), any());
        assertEquals("교육 중", result.get(0).statusLabel());
        assertEquals("교육장 감염관리 교육", result.get(0).detail());
        assertEquals("자리 비움", result.get(1).statusLabel());
        assertNull(result.get(1).detail());
        assertFalse(result.get(1).available());
        assertEquals("내과", result.get(1).departmentName());
    }

    @Test
    void 같은_사람의_기록_여러_개_중_마지막이_현재_상태다() {
        UserEntity me = user(1, "나");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me));
        when(attendanceRepository.findByInstitutionAndPeriod(anyString(), any(), any())).thenReturn(List.of(
                record(me, AttendanceType.CHECK_IN, now.minusHours(5), null, null, null),
                record(me, AttendanceType.CHECK_OUT, now.minusHours(1), null, null, null)));

        assertEquals("퇴근", service.getTodayStatuses(1L).get(0).statusLabel());
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_조회하지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getTodayStatuses(1L));
        verify(userRepository, never()).findActiveByInstitution(anyString());
    }

    @Test
    void 진행_중_진료가_있는_의사는_근무_중이어도_진료_중으로_보인다() {
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        when(attendanceRepository.findByInstitutionAndPeriod(anyString(), any(), any())).thenReturn(List.of(
                record(doctor, AttendanceType.CHECK_IN, now.minusHours(4), null, null, null)));
        when(treatmentRepository.findInProgressDoctorIds(anyString(), any(), any())).thenReturn(List.of(1L));

        StaffStatusResponse status = service.getTodayStatuses(2L).get(0);

        assertEquals("진료 중", status.statusLabel());
        assertFalse(status.available());
    }

    @Test
    void 퇴근한_직원은_진행_중_진료가_있어도_퇴근으로_보인다() {
        UserEntity doctor = user(1, "의사");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(doctor));
        when(attendanceRepository.findByInstitutionAndPeriod(anyString(), any(), any())).thenReturn(List.of(
                record(doctor, AttendanceType.CHECK_OUT, now.minusHours(1), null, null, null)));
        when(treatmentRepository.findInProgressDoctorIds(anyString(), any(), any())).thenReturn(List.of(1L));

        assertEquals("퇴근", service.getTodayStatuses(2L).get(0).statusLabel());
    }

    @Test
    void 진료_조회는_현재_기관으로만_한다() {
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of());

        service.getTodayStatuses(1L);

        verify(treatmentRepository).findInProgressDoctorIds(eq("H001"), any(), any());
    }

    @Test
    void 내_상태는_본인_줄만_돌려주고_없으면_404다() {
        UserEntity me = user(1, "나");
        when(userRepository.findActiveByInstitution("H001")).thenReturn(List.of(me, user(2, "다")));

        assertEquals(1L, service.getMyStatus(1L).userId());
        assertThrows(com.sleekydz86.core.common.exception.custom.NotFoundException.class, () -> service.getMyStatus(99L));
    }
}
