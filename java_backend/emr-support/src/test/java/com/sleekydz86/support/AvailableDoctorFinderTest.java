package com.sleekydz86.support;

import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.service.AvailableDoctorFinder;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AvailableDoctorFinderTest {

    private final StaffStatusService statuses = mock(StaffStatusService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AvailableDoctorFinder finder = new AvailableDoctorFinder(statuses, users);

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
}
