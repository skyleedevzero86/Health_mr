package com.sleekydz86.domain.department;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.dto.OrgChartResponse;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.service.OrgChartService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrgChartServiceTest {

    private DepartmentRepository departmentRepository;
    private UserRepository userRepository;
    private OrgChartService service;

    @BeforeEach
    void setUp() {
        departmentRepository = mock(DepartmentRepository.class);
        userRepository = mock(UserRepository.class);
        service = new OrgChartService(departmentRepository, userRepository);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("H001"));
        TenantContext.setTenantId("H001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private DepartmentEntity department(long id, String name) {
        DepartmentEntity department = mock(DepartmentEntity.class);
        org.mockito.Mockito.lenient().when(department.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(department.getCode()).thenReturn("D" + id);
        org.mockito.Mockito.lenient().when(department.getName()).thenReturn(name);
        return department;
    }

    private UserEntity user(long id, String name, RoleType role, DepartmentEntity department) {
        UserEntity user = mock(UserEntity.class);
        org.mockito.Mockito.lenient().when(user.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(user.getName()).thenReturn(name);
        org.mockito.Mockito.lenient().when(user.getRole()).thenReturn(role);
        org.mockito.Mockito.lenient().when(user.getDepartment()).thenReturn(department);
        return user;
    }

    @Test
    @DisplayName("현재 기관 직원만 부서별로 묶어 보여준다")
    void groupsCurrentInstitutionStaffByDepartment() {
        // given
        DepartmentEntity internal = department(1, "내과");
        DepartmentEntity admin = department(2, "원무과");
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of(internal, admin));
        org.mockito.Mockito.doReturn(List.of(
                user(10, "가의사", RoleType.DOCTOR, internal),
                user(11, "나간호", RoleType.NURSE, internal),
                user(12, "다원무", RoleType.STAFF, admin))).when(userRepository).findActiveWithDepartmentByInstitution("H001");

        // when
        OrgChartResponse chart = service.getOrgChart();

        // then
        assertEquals("H001", chart.institutionCode());
        assertEquals(2, chart.departments().size());
        assertEquals(2, chart.departments().get(0).memberCount());
        assertEquals("가의사", chart.departments().get(0).members().get(0).name());
        assertEquals(1, chart.departments().get(1).memberCount());
        verify(userRepository).findActiveWithDepartmentByInstitution("H001");
    }

    @Test
    @DisplayName("직원이 없는 부서도 빈 목록으로 보인다")
    void showsDepartmentWithoutStaffAsEmpty() {
        // given
        org.mockito.Mockito.doReturn(List.of(department(1, "내과"))).when(departmentRepository).findAllByOrderByNameAsc();
        when(userRepository.findActiveWithDepartmentByInstitution("H001")).thenReturn(List.of());

        // when
        OrgChartResponse chart = service.getOrgChart();

        // then
        assertEquals(0, chart.departments().get(0).memberCount());
    }

    @Test
    @DisplayName("다른 기관으로 바꾸면 그 기관 직원만 조회한다")
    void queriesOnlyStaffOfSwitchedInstitution() {
        // given
        TenantContext.setTenantIds(List.of("H002"));
        TenantContext.setTenantId("H002");
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of());

        // when
        service.getOrgChart();

        // then
        verify(userRepository).findActiveWithDepartmentByInstitution("H002");
        verify(userRepository, never()).findActiveWithDepartmentByInstitution("H001");
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 조회하지 않는다")
    void forbidsAdminWithoutCurrentInstitutionAndSkipsQuery() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.getOrgChart());

        // then
        assertNotNull(thrown);
        verify(userRepository, never()).findActiveWithDepartmentByInstitution(anyString());
    }
}
