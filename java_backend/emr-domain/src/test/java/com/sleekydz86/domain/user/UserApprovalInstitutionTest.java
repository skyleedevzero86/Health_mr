package com.sleekydz86.domain.user;

import com.sleekydz86.domain.user.entity.EmploymentHistoryEntity;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import com.sleekydz86.domain.user.repository.EmploymentHistoryRepository;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.dto.WaitApprovedRequest;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserApprovalInstitutionTest {

    @Mock UserRepository userRepository;
    @Mock UserInstitutionRepository userInstitutionRepository;
    @Mock EmploymentHistoryRepository employmentHistoryRepository;
    @Mock com.sleekydz86.domain.user.repository.AccountSuspensionRepository suspensionRepository;
    @Mock AuditService auditService;
    @Mock OperationPermissionGate permissions;
    @Mock com.sleekydz86.domain.department.service.InstitutionDepartmentService institutionDepartmentService;
    @InjectMocks UserService userService;

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void enter(boolean admin) {
        TenantContext.clear();
        TenantContext.setAdmin(admin);
        TenantContext.setTenantId("T001");
        if (!admin) {
            TenantContext.setTenantIds(List.of("T001"));
        }
    }

    private UserEntity waiting(String institution) {
        UserEntity user = mock(UserEntity.class);
        lenient().when(user.getId()).thenReturn(5L);
        lenient().when(user.getInttCd()).thenReturn(institution);
        lenient().when(user.isWaitingApproval()).thenReturn(true);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        return user;
    }

    private WaitApprovedRequest request(RoleType role, List<String> institutions) {
        WaitApprovedRequest request = mock(WaitApprovedRequest.class);
        when(request.getUserId()).thenReturn(5L);
        lenient().when(request.getRole()).thenReturn(role);
        lenient().when(request.getInstitutionCodes()).thenReturn(institutions);
        return request;
    }

    @Test
    @DisplayName("시스템 관리자는 소속 병원 없이 다른 관리자를 승인하고 감사 기록을 남긴다")
    void adminApprovesAdminWithoutInstitution() {
        // given
        enter(true);
        UserEntity user = waiting("T001");

        // when
        userService.approveUserWithInstitutions(1L, request(RoleType.ADMIN, null));

        // then
        verify(user).approve(eq(RoleType.ADMIN), any());
        verify(auditService).logAuditRequired(eq(1L), eq("APPROVE"), eq("User"), eq("5"), any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = RoleType.class, names = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    @DisplayName("시스템 관리자가 아닌 역할은 소속 병원이 없거나 비어 있으면 승인되지 않는다")
    void staffNeedsInstitution(RoleType role) {
        // given
        enter(true);
        UserEntity user = waiting("T001");

        // when then
        assertThat(assertThrows(BusinessException.class, () -> userService.approveUserWithInstitutions(1L, request(role, null))).getMessage()).contains("소속 병원");
        assertThat(assertThrows(BusinessException.class, () -> userService.approveUserWithInstitutions(1L, request(role, List.of()))).getMessage()).contains("소속 병원");
        verify(user, never()).approve(any(), any());
        verify(userInstitutionRepository, never()).deleteByUserId(any());
        verifyNoInteractions(auditService);
    }

    @Test
    @DisplayName("직원 관리 담당자는 관리자와 의료진 역할이나 다른 병원 소속으로 승인할 수 없다")
    void staffManagerCannotEscalate() {
        // given
        enter(false);
        UserEntity user = waiting("T001");

        // when then
        assertThrows(ForbiddenException.class, () -> userService.approveUserWithInstitutions(
                9L, request(RoleType.ADMIN, List.of("T001"))));
        assertThrows(ForbiddenException.class, () -> userService.approveUserWithInstitutions(
                9L, request(RoleType.DOCTOR, List.of("T001"))));
        assertThrows(ForbiddenException.class, () -> userService.approveUserWithInstitutions(
                9L, request(RoleType.STAFF, List.of("T002"))));
        assertThrows(ForbiddenException.class, () -> userService.approveUserWithInstitutions(
                9L, request(RoleType.STAFF, List.of("T001", "T002"))));
        verify(user, never()).approve(any(), any());
        verify(userInstitutionRepository, never()).save(any());
        verify(userInstitutionRepository, never()).deleteByUserId(any());
        verifyNoInteractions(auditService);
    }

    @Test
    @DisplayName("다른 병원 직원과 관리자 계정은 직원 관리 담당자에게 없는 사용자로 보인다")
    void staffManagerCannotTouchForeignOrAdminAccount() {
        // given
        enter(false);
        UserEntity foreign = waiting("T002");
        UserEntity admin = mock(UserEntity.class);
        when(admin.isAdmin()).thenReturn(true);
        when(userRepository.findById(6L)).thenReturn(Optional.of(admin));

        // when then
        assertThrows(NotFoundException.class, () -> userService.retireUser(9L, 5L));
        assertThrows(NotFoundException.class, () -> userService.retireUser(9L, 6L));
        verify(foreign, never()).retire();
        verify(admin, never()).retire();
    }

    @Test
    @DisplayName("직원 관리 담당자는 자기 계정 상태를 바꿀 수 없다")
    void staffManagerCannotManageSelf() {
        // given
        enter(false);
        UserEntity self = waiting("T001");

        // when then
        assertThrows(ForbiddenException.class, () -> userService.retireUser(5L, 5L));
        verify(self, never()).retire();
    }

    @Test
    @DisplayName("고용 이력에는 현재 병원에서 일한 기간만 나온다")
    void employmentHistoryShowsOnlyCurrentInstitution() {
        // given
        enter(true);
        waiting("T001");
        when(employmentHistoryRepository.findByUser_IdOrderByTenureSequenceDesc(5L)).thenReturn(List.of(
                EmploymentHistoryEntity.builder().tenureSequence(3).inttCd("T001").build(),
                EmploymentHistoryEntity.builder().tenureSequence(2).inttCd("T002").build(),
                EmploymentHistoryEntity.builder().tenureSequence(1).build()));

        // when
        var histories = userService.getEmploymentHistories(5L);

        // then
        assertThat(histories).extracting(history -> history.tenureSequence()).containsExactly(3);
    }

    @Test
    @DisplayName("직원 관리 담당자는 권한을 관리하는 담당자와 여러 병원 소속 직원의 계정을 바꿀 수 없다")
    void staffManagerCannotTouchManagersOrSharedStaff() {
        // given
        enter(false);
        UserEntity manager = waiting("T001");
        when(permissions.managesPeople(5L)).thenReturn(true);
        UserEntity shared = mock(UserEntity.class);
        when(shared.getInttCd()).thenReturn("T001");
        when(userRepository.findById(7L)).thenReturn(Optional.of(shared));
        when(userInstitutionRepository.findInstitutionCodesByUserId(5L)).thenReturn(List.of("T001"));
        when(userInstitutionRepository.findInstitutionCodesByUserId(7L)).thenReturn(List.of("T001", "T002"));

        // when then
        assertThrows(ForbiddenException.class, () -> userService.retireUser(9L, 5L));
        assertThrows(ForbiddenException.class, () -> userService.retireUser(9L, 7L));
        verify(manager, never()).retire();
        verify(shared, never()).retire();
    }
}
