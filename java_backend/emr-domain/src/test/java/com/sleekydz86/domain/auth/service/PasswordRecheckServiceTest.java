package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordRecheckServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AccountLockService accountLockService = mock(AccountLockService.class);
    private final UserEntity user = mock(UserEntity.class);
    private final PasswordRecheckService service =
            new PasswordRecheckService(userRepository, passwordEncoder, accountLockService);

    @BeforeEach
    void setUp() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(user.canLogin()).thenReturn(true);
        when(user.getLoginIdValue()).thenReturn("doctor2");
    }

    @Test
    @DisplayName("비밀번호가 맞으면 통과하고 틀린 횟수를 지운다")
    void correctPasswordPasses() {
        // given
        when(user.verifyPassword("Right!234", passwordEncoder)).thenReturn(true);

        // when then
        assertThatCode(() -> service.require(2L, "Right!234")).doesNotThrowAnyException();
        verify(accountLockService).clearFailedAttempts("doctor2");
        verify(accountLockService, never()).recordFailedAttempt(any());
    }

    @Test
    @DisplayName("비밀번호가 틀리거나 비어 있으면 거절하고 로그인과 같은 횟수에 더한다")
    void wrongPasswordIsCounted() {
        // given when then
        assertThatThrownBy(() -> service.require(2L, "Wrong!234")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("일치하지 않습니다");
        assertThatThrownBy(() -> service.require(2L, null)).isInstanceOf(BusinessException.class);
        verify(accountLockService, org.mockito.Mockito.times(2)).recordFailedAttempt("doctor2");
        verify(accountLockService, never()).clearFailedAttempts(any());
    }

    @Test
    @DisplayName("잠긴 계정은 비밀번호가 맞아도 거절한다")
    void lockedAccountIsRefused() {
        // given
        when(accountLockService.isAccountLocked("doctor2")).thenReturn(true);
        when(user.verifyPassword("Right!234", passwordEncoder)).thenReturn(true);

        // when then
        assertThatThrownBy(() -> service.require(2L, "Right!234")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("잠겼습니다");
        verify(accountLockService, never()).clearFailedAttempts(any());
    }

    @Test
    @DisplayName("한꺼번에 온 확인이 허용 횟수를 넘으면 비밀번호를 대조하지 않고 거절한다")
    void tooManyParallelChecksAreRefused() {
        // given
        when(accountLockService.tooManyAttempts("doctor2")).thenReturn(true);

        // when then
        assertThatThrownBy(() -> service.require(2L, "Right!234")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("잠겼습니다");
        verify(user, never()).verifyPassword(any(), any());
    }

    @Test
    @DisplayName("퇴직하거나 정지된 계정은 거절한다")
    void inactiveAccountIsRefused() {
        // given
        when(user.canLogin()).thenReturn(false);

        // when then
        assertThatThrownBy(() -> service.require(2L, "Right!234")).isInstanceOf(BusinessException.class);
    }
}
