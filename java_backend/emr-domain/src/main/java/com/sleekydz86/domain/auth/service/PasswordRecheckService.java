package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PasswordRecheckService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountLockService accountLockService;

    public void require(Long userId, String password) {
        UserEntity user = userRepository.findById(userId).filter(UserEntity::canLogin)
                .orElseThrow(() -> new BusinessException("지금 쓸 수 없는 계정입니다."));
        String loginId = user.getLoginIdValue();
        if (accountLockService.isAccountLocked(loginId) || accountLockService.tooManyAttempts(loginId)) {
            throw new BusinessException("비밀번호를 여러 번 틀려 잠겼습니다. 잠시 후 다시 시도해 주세요.");
        }
        if (password == null || password.isBlank() || !user.verifyPassword(password, passwordEncoder)) {
            accountLockService.recordFailedAttempt(loginId);
            throw new BusinessException("비밀번호가 일치하지 않습니다.");
        }
        accountLockService.clearFailedAttempts(loginId);
    }
}
