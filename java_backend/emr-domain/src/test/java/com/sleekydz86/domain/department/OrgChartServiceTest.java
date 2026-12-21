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
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        when(department.getId()).thenReturn(id);
        when(department.getCode()).thenReturn("D" + id);
        when(department.getName()).thenReturn(name);
        return department;
    }

    private UserEntity user(long id, String name, RoleType role, DepartmentEntity department) {
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(id);
        when(user.getName()).thenReturn(name);
        when(user.getRole()).thenReturn(role);
        when(user.getDepartment()).thenReturn(department);
        return user;
    }

    @Test
    void 현재_기관_직원만_부서별로_묶어_보여준다() {
        DepartmentEntity internal = department(1, "내과");
        DepartmentEntity admin = department(2, "원무과");
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of(internal, admin));
        when(userRepository.findActiveWithDepartmentByInstitution("H001")).thenReturn(List.of(
                user(10, "가의사", RoleType.DOCTOR, internal),
                user(11, "나간호", RoleType.NURSE, internal),
                user(12, "다원무", RoleType.STAFF, admin)));

        OrgChartResponse chart = service.getOrgChart();

        assertEquals("H001", chart.institutionCode());
        assertEquals(2, chart.departments().size());
        assertEquals(2, chart.departments().get(0).memberCount());
        assertEquals("가의사", chart.departments().get(0).members().get(0).name());
        assertEquals(1, chart.departments().get(1).memberCount());
        verify(userRepository).findActiveWithDepartmentByInstitution("H001");
    }

    @Test
    void 직원이_없는_부서도_빈_목록으로_보인다() {
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of(department(1, "내과")));
        when(userRepository.findActiveWithDepartmentByInstitution("H001")).thenReturn(List.of());

        assertEquals(0, service.getOrgChart().departments().get(0).memberCount());
    }

    @Test
    void 다른_기관으로_바꾸면_그_기관_직원만_조회한다() {
        TenantContext.setTenantIds(List.of("H002"));
        TenantContext.setTenantId("H002");
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of());

        service.getOrgChart();

        verify(userRepository).findActiveWithDepartmentByInstitution("H002");
        verify(userRepository, never()).findActiveWithDepartmentByInstitution("H001");
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_조회하지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getOrgChart());
        verify(userRepository, never()).findActiveWithDepartmentByInstitution(anyString());
    }
}
