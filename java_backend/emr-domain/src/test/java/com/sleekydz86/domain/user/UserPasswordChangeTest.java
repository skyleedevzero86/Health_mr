package com.sleekydz86.domain.user;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserPasswordChangeTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock TokenBlacklistService tokenBlacklistService;
    @Mock EventPublisher eventPublisher;
    @InjectMocks UserService userService;

    @Test
    @DisplayName("지금 비밀번호가 틀리면 서버 오류가 아니라 이유를 담은 400 으로 거절하고 아무것도 바꾸지 않는다")
    void rejectsWrongPasswordWithReason() {
        // given
        UserEntity user = mock(UserEntity.class);
        when(user.verifyPassword("Wrong1!x", passwordEncoder)).thenReturn(false);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));

        // when then
        assertThatThrownBy(() -> userService.changePassword(5L, "Wrong1!x", "Abcdef1!"))
                .isInstanceOfSatisfying(BusinessException.class, error -> org.assertj.core.api.Assertions.assertThat(error.getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_ERROR))
                .hasMessage("기존 비밀번호가 일치하지 않습니다.");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(tokenBlacklistService, eventPublisher);
    }

    @Test
    @DisplayName("지금 비밀번호가 맞으면 바꾸고 이 직원의 로그인을 모두 끝낸다")
    void changesPasswordAndEndsSessions() {
        // given
        UserEntity user = mock(UserEntity.class);
        when(user.verifyPassword("Before1!", passwordEncoder)).thenReturn(true);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));

        // when
        userService.changePassword(5L, "Before1!", "Abcdef1!");

        // then
        verify(user).changePassword("Abcdef1!", passwordEncoder);
        verify(userRepository).save(user);
        verify(tokenBlacklistService).revokeUserTokens(5L);
    }
}
