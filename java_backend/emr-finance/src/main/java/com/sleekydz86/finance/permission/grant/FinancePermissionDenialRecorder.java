package com.sleekydz86.finance.permission.grant;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class FinancePermissionDenialRecorder {

    private final FinancePermissionDenialRepository denialRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String institutionCode, Long userId, FinancePermission permission) {
        LocalDateTime now = LocalDateTime.now();
        denialRepository.recordAttempt(institutionCode, userId, permission.name(), now.toLocalDate(), now);
    }
}
