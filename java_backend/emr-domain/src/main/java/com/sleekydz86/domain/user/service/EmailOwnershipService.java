package com.sleekydz86.domain.user.service;

import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.audit.service.AuditHistoryService;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.domain.auth.service.EmailVerificationService;
import com.sleekydz86.domain.auth.service.PasswordRecheckService;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.user.entity.UserEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class EmailOwnershipService {

    static final String VERIFIED = "EMAIL_VERIFIED_BY_SELF";
    static final String CHANGED_BY_ADMIN = "EMAIL_CHANGED_BY_ADMIN";
    private static final String AUDIT_TARGET = "UserEmail";
    private static final String CODE_ACCOUNT = "email-change:";

    private final PasswordRecheckService passwordRecheckService;
    private final EmailVerificationService emailVerificationService;
    private final AuditService auditService;
    private final AuditHistoryService auditHistoryService;
    private final BlindIndexService blindIndexService;

    public void sendCode(Long userId, String email, String currentPassword) {
        passwordRecheckService.require(userId, currentPassword);
        if (!emailVerificationService.sendVerificationCode(CODE_ACCOUNT + userId, Email.of(email).getValue(), "이메일 확인 인증 코드")) {
            throw new BusinessException("인증 코드를 지금 보낼 수 없습니다. 1분 뒤 다시 시도해 주세요.");
        }
    }

    public void requireOwner(Long userId, Email email, String currentPassword, String code) {
        if (currentPassword == null || currentPassword.isBlank() || code == null || code.isBlank()) {
            throw new BusinessException("이메일을 바꾸려면 내정보 변경하기에서 지금 비밀번호와 새 이메일로 받은 인증 코드를 입력해 주세요.");
        }
        passwordRecheckService.require(userId, currentPassword);
        if (!emailVerificationService.verifyCode(CODE_ACCOUNT + userId, email.getValue(), code.trim())) {
            throw new BusinessException("인증 코드가 맞지 않거나 시간이 지났습니다. 코드를 다시 받아 주세요.");
        }
    }

    public void recordVerified(UserEntity user, Email confirmed) {
        record(user.getId(), user, VERIFIED, confirmed);
    }

    public void recordChangedByAdmin(Long actorId, UserEntity user) {
        record(actorId, user, CHANGED_BY_ADMIN, user.getEmail());
    }

    public void notifyPrevious(Email previous) {
        String address = previous == null ? null : UnreadableValue.orNull(previous.getValue());
        if (address == null) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                emailVerificationService.notify(address, "이메일 변경 안내",
                        "계정의 이메일이 다른 주소로 바뀌었습니다. 본인이 바꾸지 않았다면 바로 시스템 운영자에게 연락해 주세요.");
            }
        });
    }

    public boolean needsConfirmation(UserEntity user) {
        String current = user.getEmail() == null ? null : blindIndexService.hmacEmail(user.getEmailValue());
        return auditHistoryService.last(AUDIT_TARGET, String.valueOf(user.getId()))
                .filter(last -> VERIFIED.equals(last.getActionType()) && current != null
                        && last.getAfterData() != null && last.getAfterData().contains(current))
                .isEmpty();
    }

    private void record(Long actorId, UserEntity user, String action, Email email) {
        auditService.logAuditRequired(actorId, action, AUDIT_TARGET, String.valueOf(user.getId()), null,
                Map.of("emailHash", blindIndexService.hmacEmail(email.getValue())), null, null);
        String loginId = user.getLoginIdValue();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                emailVerificationService.discardCode(loginId);
            }
        });
    }
}
