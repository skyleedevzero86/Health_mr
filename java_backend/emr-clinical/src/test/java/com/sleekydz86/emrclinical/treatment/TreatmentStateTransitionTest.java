package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TreatmentStateTransitionTest {

    @Mock TreatmentRepository treatmentRepository;
    @Mock ObjectProvider<com.sleekydz86.core.clinical.TreatmentPaymentGuard> treatmentPaymentGuard;
    @Mock com.sleekydz86.core.event.publisher.EventPublisher eventPublisher;
    @Mock com.sleekydz86.emrclinical.treatment.notification.TreatmentNotificationService treatmentNotificationService;
    @InjectMocks TreatmentService treatmentService;

    TreatmentEntity treatment;

    @org.junit.jupiter.api.AfterEach
    void clearTenant() {
        com.sleekydz86.core.tenant.TenantContext.clear();
    }

    @BeforeEach
    void setUp() {
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
        treatment = TreatmentEntity.builder().treatmentType(TreatmentType.OUTPATIENT).build();
        ReflectionTestUtils.setField(treatmentService, "autoCompleteReservationOnTreatmentComplete", false);
        lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(treatment));
        lenient().when(treatmentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void 시작하지_않은_진료는_완료할_수_없다() {
        assertThrows(BusinessException.class,
                () -> treatmentService.completeTreatment(1L, new TreatmentCompleteRequest()));

        assertEquals(TreatmentStatus.PENDING, treatment.getTreatmentStatus());
        assertNull(treatment.getTreatmentEndTime());
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    void 엔티티도_시작_전_완료를_막는다() {
        assertThrows(IllegalStateException.class, () -> treatment.complete("메모"));
    }

    @Test
    void 시작하면_진행_중이_되고_시작_시각이_남는다() {
        treatmentService.startTreatment(1L);

        assertEquals(TreatmentStatus.IN_PROGRESS, treatment.getTreatmentStatus());
        assertNotNull(treatment.getTreatmentStartTime());
    }

    @Test
    void 이미_진행_중인_진료는_다시_시작할_수_없다() {
        treatmentService.startTreatment(1L);

        assertThrows(BusinessException.class, () -> treatmentService.startTreatment(1L));
    }

    @Test
    void 취소된_진료는_시작할_수_없다() {
        treatmentService.cancelTreatment(1L, "환자 요청");

        assertThrows(BusinessException.class, () -> treatmentService.startTreatment(1L));
        assertEquals(TreatmentStatus.CANCELLED, treatment.getTreatmentStatus());
    }

    @Test
    void 취소된_진료는_다시_취소하거나_완료할_수_없다() {
        treatmentService.cancelTreatment(1L, "환자 요청");

        assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(1L, "다시"));
        assertThrows(BusinessException.class,
                () -> treatmentService.completeTreatment(1L, new TreatmentCompleteRequest()));
    }

    @Test
    void 엔티티는_이미_취소된_진료의_재취소를_막는다() {
        treatment.cancel("사유");

        assertThrows(IllegalStateException.class, () -> treatment.cancel("다시"));
    }

    @Test
    void 시작_완료_취소는_모두_행_잠금_조회를_거친다() {
        treatmentService.startTreatment(1L);
        treatmentService.cancelTreatment(1L, "사유");

        verify(treatmentRepository, org.mockito.Mockito.times(2)).findByIdAndInttCdForUpdate(1L, "T001");
        verify(treatmentRepository, never()).findById(any());
    }

    @Test
    void 없는_진료는_404이다() {
        lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(99L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> treatmentService.startTreatment(99L));
        assertThrows(NotFoundException.class,
                () -> treatmentService.completeTreatment(99L, new TreatmentCompleteRequest()));
        assertThrows(NotFoundException.class, () -> treatmentService.cancelTreatment(99L, "사유"));
    }

    @Test
    void 다른_기관의_진료은_조회되지_않아_404이고_상태가_바뀌지_않는다() {
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");
        org.mockito.Mockito.lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "T002")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> treatmentService.startTreatment(1L));
        assertThrows(NotFoundException.class, () -> treatmentService.completeTreatment(1L, new TreatmentCompleteRequest()));
        assertThrows(NotFoundException.class, () -> treatmentService.cancelTreatment(1L, "사유"));
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_잠금_조회_전에_403이다() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setAdmin(true);

        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.startTreatment(1L));
        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.completeTreatment(1L, new TreatmentCompleteRequest()));
        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.cancelTreatment(1L, "사유"));
        verify(treatmentRepository, never()).findByIdAndInttCdForUpdate(any(), any());
    }

    @Test
    void 완료_알림은_커밋_전에는_보내지_않고_커밋_뒤에만_보낸다() {
        Runnable notification = mock(Runnable.class);
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(notification);
        treatmentService.startTreatment(1L);
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            treatmentService.completeTreatment(1L, new TreatmentCompleteRequest());

            verify(notification, never()).run();
            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(notification, org.mockito.Mockito.times(1)).run();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 완료가_롤백되면_알림을_보내지_않는다() {
        Runnable notification = mock(Runnable.class);
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(notification);
        treatmentService.startTreatment(1L);
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            treatmentService.completeTreatment(1L, new TreatmentCompleteRequest());

            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(
                            org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(notification, never()).run();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 완료_이벤트에는_현재_기관_코드가_실린다() {
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(() -> { });
        treatmentService.startTreatment(1L);
        org.mockito.ArgumentCaptor<com.sleekydz86.core.event.domain.TreatmentCompletedEvent> captor =
                org.mockito.ArgumentCaptor.forClass(com.sleekydz86.core.event.domain.TreatmentCompletedEvent.class);

        treatmentService.completeTreatment(1L, new TreatmentCompleteRequest());

        verify(eventPublisher).publish(captor.capture());
        assertEquals("T001", captor.getValue().institutionCode());
    }

    @Test
    void 같은_취소를_반복해도_이벤트는_한_번만_발행된다() {
        treatmentService.cancelTreatment(1L, "사유");

        assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(1L, "사유"));
        assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(1L, "사유"));

        verify(eventPublisher, org.mockito.Mockito.times(1)).publish(any());
        verify(treatmentRepository, org.mockito.Mockito.times(1)).save(any());
    }
}
