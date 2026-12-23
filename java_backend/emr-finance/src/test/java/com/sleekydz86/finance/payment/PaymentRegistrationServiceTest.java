package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.service.PaymentRegistrationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRegistrationServiceTest {

    private static final String KEY = "payment-1234567890";

    private final PaymentService paymentService = mock(PaymentService.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final PaymentRegistrationService service =
            new PaymentRegistrationService(paymentService, idempotencyService);
    private final Map<String, String> stored = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantIds(java.util.List.of("T001"));
        TenantContext.setTenantId("T001");
        when(idempotencyService.claim(anyString(), anyString(), anyLong()))
                .thenAnswer(call -> stored.putIfAbsent(call.getArgument(0), call.getArgument(1)) == null);
        when(idempotencyService.read(anyString())).thenAnswer(call -> stored.get(call.<String>getArgument(0)));
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private static PaymentRegisterRequest request(long treatmentId) {
        return new PaymentRegisterRequest(treatmentId, PaymentMethod.CASH);
    }

    @Test
    @DisplayName("요청 키가 없거나 형식이 틀리면 등록하지 않고 거부한다")
    void rejectsMissingOrInvalidKey() {
        // given
        String[] keys = {null, "", "short", "has space here", "a".repeat(101)};

        // when
        // then
        for (String key : keys) {
            assertThatThrownBy(() -> service.register(1L, key, request(9L))).isInstanceOf(ValidationException.class);
        }
        verify(paymentService, never()).registerPayment(any());
    }

    @Test
    @DisplayName("같은 키에 다른 내용이 오면 중복 오류로 거부한다")
    void rejectsSameKeyWithDifferentBody() {
        // given
        service.register(1L, KEY, request(9L));

        // when
        // then
        assertThatThrownBy(() -> service.register(1L, KEY, request(10L))).isInstanceOf(DuplicateException.class);
        verify(paymentService, times(1)).registerPayment(any());
    }

    @Test
    @DisplayName("같은 요청을 다시 보내면 새로 만들지 않고 기존 수납을 돌려준다")
    void returnsExistingPaymentOnRetry() {
        // given
        PaymentResponse existing = mock(PaymentResponse.class);
        service.register(1L, KEY, request(9L));
        when(paymentService.findRegisteredPayment(9L)).thenReturn(Optional.of(existing));

        // when
        PaymentResponse result = service.register(1L, KEY, request(9L));

        // then
        assertThat(result).isSameAs(existing);
        verify(paymentService, times(1)).registerPayment(any());
    }

    @Test
    @DisplayName("다른 사용자와 다른 기관은 같은 키를 써도 서로의 응답을 받지 않는다")
    void separatesKeyByUserAndInstitution() {
        // given
        service.register(1L, KEY, request(9L));

        // when
        service.register(2L, KEY, request(9L));
        TenantContext.setTenantIds(java.util.List.of("T002"));
        TenantContext.setTenantId("T002");
        service.register(1L, KEY, request(9L));

        // then
        verify(paymentService, times(3)).registerPayment(any());
        verify(paymentService, never()).findRegisteredPayment(anyLong());
    }

    @Test
    @DisplayName("저장소 장애면 데이터베이스 제약에 맡기고 등록한다")
    void registersWhenStoreIsUnavailable() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong()))
                .thenThrow(new IllegalStateException("저장소 장애"));

        // when
        service.register(1L, KEY, request(9L));

        // then
        verify(paymentService, times(1)).registerPayment(any());
    }

    @Test
    @DisplayName("등록에 실패하면 키를 풀어 고친 요청을 받을 수 있다")
    void releasesKeyOnFailure() {
        // given
        when(paymentService.registerPayment(any())).thenThrow(new IllegalStateException("실패"));

        // when
        assertThatThrownBy(() -> service.register(1L, KEY, request(9L))).isInstanceOf(IllegalStateException.class);

        // then
        verify(idempotencyService).delete("payment_register:T001:1:" + KEY);
    }

    @Test
    @DisplayName("동시에 온 같은 요청은 중복 오류 대신 먼저 만든 수납을 돌려준다")
    void concurrentRetryReturnsRegisteredPayment() {
        // given
        PaymentResponse existing = mock(PaymentResponse.class);
        stored.put("payment_register:T001:1:" + KEY, "9:CASH");
        when(paymentService.findRegisteredPayment(9L)).thenReturn(Optional.empty(), Optional.of(existing));
        when(paymentService.registerPayment(any())).thenThrow(new DuplicateException("이미 등록"));

        // when
        PaymentResponse result = service.register(1L, KEY, request(9L));

        // then
        assertThat(result).isSameAs(existing);
    }
}
