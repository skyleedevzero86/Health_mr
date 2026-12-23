package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRegistrationService {

    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,100}");
    private static final long KEY_TTL_SECONDS = 3600L;

    private final PaymentService paymentService;
    private final IdempotencyService idempotencyService;

    public PaymentResponse register(Long userId, String requestKey, PaymentRegisterRequest request) {
        if (requestKey == null || !REQUEST_KEY.matcher(requestKey).matches()) {
            throw new ValidationException("X-Idempotency-Key 헤더는 영문 숫자와 . _ : - 로 8자에서 100자여야 합니다.");
        }
        if (userId == null) {
            throw new ValidationException("요청 사용자를 확인할 수 없습니다.");
        }
        String key = "payment_register:" + TenantContext.requireTenantId() + ":" + userId + ":" + requestKey;
        String fingerprint = request.getTreatmentId() + ":" + request.getPaymentMethod();

        boolean first;
        String stored = null;
        try {
            first = idempotencyService.claim(key, fingerprint, KEY_TTL_SECONDS);
            if (!first) {
                stored = idempotencyService.read(key);
            }
        } catch (RuntimeException exception) {
            log.warn("중복 방지 저장소에 접속할 수 없어 데이터베이스 제약으로만 중복을 막습니다", exception);
            return paymentService.registerPayment(request);
        }

        boolean retry = !first && stored != null;
        if (retry) {
            if (!stored.equals(fingerprint)) {
                throw new DuplicateException("같은 요청 키로 다른 내용의 수납 등록을 요청했습니다.");
            }
            Optional<PaymentResponse> registered = paymentService.findRegisteredPayment(request.getTreatmentId());
            if (registered.isPresent()) {
                return registered.get();
            }
        }

        try {
            return paymentService.registerPayment(request);
        } catch (DuplicateException exception) {
            if (retry) {
                Optional<PaymentResponse> registered = paymentService.findRegisteredPayment(request.getTreatmentId());
                if (registered.isPresent()) {
                    return registered.get();
                }
            }
            release(first, key);
            throw exception;
        } catch (RuntimeException exception) {
            release(first, key);
            throw exception;
        }
    }

    private void release(boolean first, String key) {
        if (!first) {
            return;
        }
        try {
            idempotencyService.delete(key);
        } catch (RuntimeException exception) {
            log.warn("중복 방지 키를 지우지 못했습니다", exception);
        }
    }
}
