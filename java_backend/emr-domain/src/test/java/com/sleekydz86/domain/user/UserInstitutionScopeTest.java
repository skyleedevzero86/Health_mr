package com.sleekydz86.domain.user;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserInstitutionScopeTest {

    @Mock UserRepository userRepository;
    @Mock UserInstitutionRepository userInstitutionRepository;
    @InjectMocks UserService userService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 같은_기관_소속_사용자만_조회된다() {
        UserEntity user = mock(UserEntity.class);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(userInstitutionRepository.findByUserIdAndInstitutionCode(5L, "T001")).thenReturn(Optional.of(mock(UserInstitution.class)));

        assertEquals(user, userService.getUserInInstitution(5L));
    }

    @Test
    void 다른_기관_사용자는_없는_사용자와_같은_404다() {
        when(userRepository.findById(6L)).thenReturn(Optional.of(mock(UserEntity.class)));
        when(userInstitutionRepository.findByUserIdAndInstitutionCode(6L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> userService.getUserInInstitution(6L));
    }

    @Test
    void 부서별_조회는_현재_기관_사용자_중에서만_고른다() {
        DepartmentEntity dept = mock(DepartmentEntity.class);
        when(dept.getId()).thenReturn(3L);
        UserEntity inDept = mock(UserEntity.class);
        UserEntity other = mock(UserEntity.class);
        when(inDept.getDepartment()).thenReturn(dept);
        when(other.getDepartment()).thenReturn(null);
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(inDept, other));

        assertEquals(List.of(inDept), userService.getUsersByDepartmentInInstitution(3L));
        verify(userRepository, never()).findByDepartmentId(3L);
    }

    @Test
    void 현재_기관이_없는_일반_사용자는_403이다() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001", "T002"));

        assertThrows(ForbiddenException.class, () -> userService.getUserInInstitution(5L));
    }

    @Test
    void 역할별_조회는_현재_기관_직원_중에서만_고른다() {
        UserEntity doctor = mock(UserEntity.class);
        UserEntity nurse = mock(UserEntity.class);
        when(doctor.getRole()).thenReturn(com.sleekydz86.domain.user.type.RoleType.DOCTOR);
        when(nurse.getRole()).thenReturn(com.sleekydz86.domain.user.type.RoleType.NURSE);
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(doctor, nurse));

        assertEquals(List.of(doctor), userService.getUsersByRoleInInstitution(com.sleekydz86.domain.user.type.RoleType.DOCTOR));
        verify(userRepository, never()).findAllByRole(com.sleekydz86.domain.user.type.RoleType.DOCTOR);
    }
}
