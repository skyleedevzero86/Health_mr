package com.sleekydz86.domain.user;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.user.dto.WaitApprovedRequest;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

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
    @InjectMocks UserService userService;

    @Test
    @DisplayName("소속 기관 없이 관리자를 승인할 수 없고 역할도 바뀌지 않는다")
    void adminApprovalRequiresInstitution() {
        // given
        UserEntity user = mock(UserEntity.class);
        when(user.isWaitingApproval()).thenReturn(true);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        WaitApprovedRequest request = mock(WaitApprovedRequest.class);
        when(request.getUserId()).thenReturn(5L);
        when(request.getRole()).thenReturn(RoleType.ADMIN);

        // when
        assertThrows(BusinessException.class, () -> userService.approveUserWithInstitutions(request));

        // then
        verify(user, never()).approve(any(), any());
        verifyNoInteractions(userInstitutionRepository);
    }
}
