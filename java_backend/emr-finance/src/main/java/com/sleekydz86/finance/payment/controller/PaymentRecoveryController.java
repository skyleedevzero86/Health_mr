package com.sleekydz86.finance.payment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminService;
import com.sleekydz86.finance.payment.recovery.RecoveryCaseState;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "결제 복구")
@RestController
@RequestMapping("/api/payment/recovery")
@RequiredArgsConstructor
public class PaymentRecoveryController {

    private final PaymentRecoveryAdminService recoveryService;

    @Operation(summary = "수납 복구 대상 목록 조회",
            description = "진료는 끝났지만 수납이 만들어지지 않은 건을 보여 준다")
    @GetMapping
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_RECOVERY_VIEW"})
    public PaymentRecoveryAdminService.RecoveryPage list(
            @RequestParam(required = false) RecoveryCaseState state,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return recoveryService.list(state, page, size);
    }

    @Operation(summary = "수납 생성 다시 시도")
    @PostMapping("/{treatmentId}/retry")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_RECOVERY_VIEW", "PAYMENT_RECOVERY_RETRY"})
    public Map<String, Object> retry(@PathVariable Long treatmentId, @AuthUser Long userId) {
        PaymentRecoveryAdminService.RetryOutcome outcome = recoveryService.retry(userId, treatmentId);
        return Map.of("result", outcome.name());
    }
}
