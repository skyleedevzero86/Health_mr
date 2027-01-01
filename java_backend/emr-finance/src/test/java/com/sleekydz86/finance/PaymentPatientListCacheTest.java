package com.sleekydz86.finance;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.repository.PaymentTransactionRepository;
import com.sleekydz86.finance.payment.service.PaymentCalculationService;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentValidationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentPatientListCacheTest {

    private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);
    private static final Pageable FIRST_PAGE_BY_ID = PageRequest.of(0, 20, Sort.by("paymentId"));

    private PaymentRepository paymentRepository;
    private PaymentService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        paymentRepository = mock(PaymentRepository.class);
        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        GenericJackson2JsonRedisSerializer serializer = new GenericJackson2JsonRedisSerializer();
        Map<String, byte[]> stored = new HashMap<>();
        lenient().when(redisTemplate.opsForValue()).thenReturn(values);
        lenient().when(values.get(anyString())).thenAnswer(call -> serializer.deserialize(stored.get(call.<String>getArgument(0))));
        lenient().doAnswer(call -> stored.put(call.getArgument(0), serializer.serialize(call.getArgument(1))))
                .when(values).set(anyString(), any(), anyLong(), any());
        service = new PaymentService(paymentRepository, mock(TreatmentService.class), mock(PatientService.class),
                mock(PaymentCalculationService.class), new PaymentValidationService(), mock(EventPublisher.class),
                mock(PaymentNotificationService.class), redisTemplate, mock(AuditService.class),
                mock(PaymentTransactionRepository.class), mock(PaymentRecalculationIssueService.class));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("수납 내역이 있는 환자의 목록을 실제 저장 형식에서도 읽는다")
    void listWithPaymentsIsReadable() {
        // given
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(904L);
        PaymentEntity payment = mock(PaymentEntity.class);
        when(payment.getPaymentId()).thenReturn(903L);
        when(payment.getTreatmentEntity()).thenReturn(treatment);
        when(payment.getPaymentDate()).thenReturn(LocalDateTime.of(2026, 12, 23, 18, 0));
        when(paymentRepository.findByPatientNoAndInttCd(905L, "T001", FIRST_PAGE_BY_ID))
                .thenReturn(new PageImpl<>(List.of(payment), FIRST_PAGE, 1));

        // when
        Page<PaymentResponse> page = service.getPaymentsByPatientNo(905L, FIRST_PAGE);

        // then
        assertThat(page.getContent()).extracting(PaymentResponse::getPaymentId).containsExactly(903L);
    }

    @Test
    @DisplayName("수납 내역이 없는 환자의 목록을 두 번 읽어도 실패하지 않는다")
    void emptyListIsReadableTwice() {
        // given
        when(paymentRepository.findByPatientNoAndInttCd(904L, "T001", FIRST_PAGE_BY_ID))
                .thenReturn(new PageImpl<>(List.of(), FIRST_PAGE, 0));

        // when
        service.getPaymentsByPatientNo(904L, FIRST_PAGE);
        Page<PaymentResponse> second = service.getPaymentsByPatientNo(904L, FIRST_PAGE);

        // then
        assertThat(second.getTotalElements()).isZero();
    }
}
