package com.sleekydz86.emrclinical;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.repository.DoctorNurseRepository;
import com.sleekydz86.emrclinical.checkin.service.DoctorNurseService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DoctorNurseServiceTest {

    private final DoctorNurseRepository repository = mock(DoctorNurseRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DoctorNurseService service = new DoctorNurseService(repository, users, mock(AuditService.class));

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        List<UserEntity> staff = List.of(user(5L, RoleType.DOCTOR, 3L), user(21L, RoleType.NURSE, 3L),
                user(22L, RoleType.NURSE, 4L));
        when(users.findActiveByInstitution("T001")).thenReturn(staff);
    }

    private UserEntity user(Long id, RoleType role, Long departmentId) {
        DepartmentEntity department = mock(DepartmentEntity.class);
        when(department.getId()).thenReturn(departmentId);
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(id);
        when(user.getRole()).thenReturn(role);
        when(user.getDepartment()).thenReturn(department);
        return user;
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("같은 기관 간호사가 아닌 번호는 거부하고 기존 지정을 지우지 않는다")
    void rejectsOutsider() {
        // given
        List<Long> requested = List.of(21L, 99L);

        // when then
        assertThatThrownBy(() -> service.replace(5L, requested)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("다른 진료과 간호사는 지정할 수 없다")
    void rejectsOtherDepartment() {
        // given
        List<Long> requested = List.of(22L);

        // when then
        assertThatThrownBy(() -> service.replace(5L, requested)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("지정을 바꾸면 현재 기관의 내 지정만 지우고 다시 저장한다")
    void replacesOnlyMine() {
        // given
        List<Long> requested = List.of(21L);

        // when
        service.replace(5L, requested);

        // then
        verify(repository).deleteForDoctor("T001", 5L);
    }
}
