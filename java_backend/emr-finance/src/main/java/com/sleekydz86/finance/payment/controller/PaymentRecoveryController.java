package com.sleekydz86.finance.payment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminService;
import com.sleekydz86.finance.payment.recovery.RecoveryCaseState;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/payment/recovery")
@RequiredArgsConstructor
public class PaymentRecoveryController {

    private final PaymentRecoveryAdminService recoveryService;

    @GetMapping
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_RECOVERY_VIEW"})
    public PaymentRecoveryAdminService.RecoveryPage list(
            @RequestParam(required = false) RecoveryCaseState state,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return recoveryService.list(state, page, size);
    }

    @PostMapping("/{treatmentId}/retry")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_RECOVERY_VIEW", "PAYMENT_RECOVERY_RETRY"})
    public Map<String, Object> retry(@PathVariable Long treatmentId, @AuthUser Long userId) {
        PaymentRecoveryAdminService.RetryOutcome outcome = recoveryService.retry(userId, treatmentId);
        return Map.of("result", outcome.name());
    }
}
