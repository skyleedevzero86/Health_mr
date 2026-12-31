package com.sleekydz86.domain.user;

import com.sleekydz86.core.audit.service.AuditService;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserInstitutionScopeTest {

    @Mock UserRepository userRepository;
    @Mock UserInstitutionRepository userInstitutionRepository;
    @Mock AuditService auditService;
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
    @DisplayName("같은 기관 소속 사용자만 조회된다")
    void returnsUserBelongingToSameInstitution() {
        // given
        UserEntity user = mock(UserEntity.class);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(userInstitutionRepository.findByUserIdAndInstitutionCode(5L, "T001")).thenReturn(Optional.of(mock(UserInstitution.class)));

        // when
        UserEntity found = userService.getUserInInstitution(5L);

        // then
        assertEquals(user, found);
    }

    @Test
    @DisplayName("다른 기관 사용자는 없는 사용자와 같은 404다")
    void userOfOtherInstitutionIsNotFoundLikeMissingUser() {
        // given
        when(userRepository.findById(6L)).thenReturn(Optional.of(mock(UserEntity.class)));
        when(userInstitutionRepository.findByUserIdAndInstitutionCode(6L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> userService.getUserInInstitution(6L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("조회 기록을 남기지 못하면 직원 상세를 주지 않는다")
    void staffDetailIsRefusedWhenReadRecordFails() {
        // given
        when(userRepository.findById(5L)).thenReturn(Optional.of(mock(UserEntity.class)));
        when(userInstitutionRepository.findByUserIdAndInstitutionCode(5L, "T001")).thenReturn(Optional.of(mock(UserInstitution.class)));
        doThrow(new IllegalStateException("기록 저장 실패")).when(auditService).logRead(1L, "User", "5", null);

        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> userService.readUserInInstitution(1L, 5L));

        // then
        assertEquals("기록 저장 실패", thrown.getMessage());
    }

    @Test
    @DisplayName("부서별 조회는 현재 기관 사용자 중에서만 고른다")
    void departmentLookupPicksOnlyFromCurrentInstitutionUsers() {
        // given
        DepartmentEntity dept = mock(DepartmentEntity.class);
        when(dept.getId()).thenReturn(3L);
        UserEntity inDept = mock(UserEntity.class);
        UserEntity other = mock(UserEntity.class);
        when(inDept.getDepartment()).thenReturn(dept);
        when(other.getDepartment()).thenReturn(null);
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(inDept, other));

        // when
        List<UserEntity> result = userService.getUsersByDepartmentInInstitution(3L);

        // then
        assertEquals(List.of(inDept), result);
        verify(userRepository, never()).findByDepartmentId(3L);
    }

    @Test
    @DisplayName("현재 기관이 없는 일반 사용자는 403이다")
    void regularUserWithoutCurrentInstitutionIsForbidden() {
        // given
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001", "T002"));

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> userService.getUserInInstitution(5L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("역할별 조회는 현재 기관 직원 중에서만 고른다")
    void roleLookupPicksOnlyFromCurrentInstitutionStaff() {
        // given
        UserEntity doctor = mock(UserEntity.class);
        UserEntity nurse = mock(UserEntity.class);
        when(doctor.getRole()).thenReturn(com.sleekydz86.domain.user.type.RoleType.DOCTOR);
        when(nurse.getRole()).thenReturn(com.sleekydz86.domain.user.type.RoleType.NURSE);
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(doctor, nurse));

        // when
        List<UserEntity> result = userService.getUsersByRoleInInstitution(com.sleekydz86.domain.user.type.RoleType.DOCTOR);

        // then
        assertEquals(List.of(doctor), result);
        verify(userRepository, never()).findAllByRole(com.sleekydz86.domain.user.type.RoleType.DOCTOR);
    }
}
