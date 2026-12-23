package com.sleekydz86.domain.user;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDepartmentChangeAuditTest {

    @Mock UserRepository userRepository;
    @Mock DepartmentRepository departmentRepository;
    @Mock AuditService auditService;
    @InjectMocks UserService userService;

    @Test
    @DisplayName("부서를 바꾸면 변경 전후 부서 번호만 기록한다")
    void recordsOnlyDepartmentIds() {
        // given
        DepartmentEntity before = mock(DepartmentEntity.class);
        when(before.getId()).thenReturn(1L);
        DepartmentEntity after = mock(DepartmentEntity.class);
        when(after.getId()).thenReturn(2L);
        UserEntity user = mock(UserEntity.class);
        when(user.getDepartment()).thenReturn(before);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(after));
        when(userRepository.save(user)).thenReturn(user);

        // when
        userService.changeDepartment(9L, 5L, 2L);

        // then
        verify(user).changeDepartment(after);
        verify(auditService).logAuditRequired(9L, "UPDATE", "UserDepartment", "5",
                Map.of("departmentId", 1L), Map.of("departmentId", 2L), null, null);
    }
}
