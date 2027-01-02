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
import org.junit.jupiter.api.DisplayName;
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
    @Mock com.sleekydz86.core.audit.service.AuditService auditService;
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
        com.sleekydz86.domain.user.entity.UserEntity doctor = mock(com.sleekydz86.domain.user.entity.UserEntity.class);
        lenient().when(doctor.getId()).thenReturn(7L);
        lenient().when(doctor.getRole()).thenReturn(com.sleekydz86.domain.user.type.RoleType.DOCTOR);
        treatment = TreatmentEntity.builder().treatmentType(TreatmentType.OUTPATIENT).treatmentDoc(doctor).build();
        ReflectionTestUtils.setField(treatmentService, "autoCompleteReservationOnTreatmentComplete", false);
        lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(treatment));
        lenient().when(treatmentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("시작하지 않은 진료는 완료할 수 없다")
    void completeRejectsTreatmentThatWasNotStarted() {
        // given
        TreatmentCompleteRequest request = latest();

        // when
        BusinessException thrown = assertThrows(BusinessException.class,
                () -> treatmentService.completeTreatment(7L, 1L, request));

        // then
        assertNotNull(thrown);
        assertEquals(TreatmentStatus.PENDING, treatment.getTreatmentStatus());
        assertNull(treatment.getTreatmentEndTime());
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("엔티티도 시작 전 완료를 막는다")
    void entityRejectsCompletionBeforeStart() {
        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> treatment.complete("메모"));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("시작하면 진행 중이 되고 시작 시각이 남는다")
    void startMovesTreatmentToInProgressAndRecordsStartTime() {
        // when
        treatmentService.startTreatment(1L);

        // then
        assertEquals(TreatmentStatus.IN_PROGRESS, treatment.getTreatmentStatus());
        assertNotNull(treatment.getTreatmentStartTime());
    }

    @Test
    @DisplayName("이미 진행 중인 진료는 다시 시작할 수 없다")
    void startRejectsTreatmentAlreadyInProgress() {
        // given
        treatmentService.startTreatment(1L);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> treatmentService.startTreatment(1L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("취소된 진료는 시작할 수 없다")
    void startRejectsCancelledTreatment() {
        // given
        treatmentService.cancelTreatment(7L, 1L, "환자 요청");

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> treatmentService.startTreatment(1L));

        // then
        assertNotNull(thrown);
        assertEquals(TreatmentStatus.CANCELLED, treatment.getTreatmentStatus());
    }

    @Test
    @DisplayName("취소된 진료는 다시 취소하거나 완료할 수 없다")
    void cancelledTreatmentCannotBeCancelledAgainOrCompleted() {
        // given
        treatmentService.cancelTreatment(7L, 1L, "환자 요청");

        // when
        BusinessException cancelThrown = assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(7L, 1L, "다시"));
        BusinessException completeThrown = assertThrows(BusinessException.class,
                () -> treatmentService.completeTreatment(7L, 1L, latest()));

        // then
        assertNotNull(cancelThrown);
        assertNotNull(completeThrown);
    }

    @Test
    @DisplayName("엔티티는 이미 취소된 진료의 재취소를 막는다")
    void entityRejectsCancellingAlreadyCancelledTreatment() {
        // given
        treatment.cancel("사유");

        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> treatment.cancel("다시"));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("시작 완료 취소는 모두 행 잠금 조회를 거친다")
    void startAndCancelAllGoThroughRowLockingLookup() {
        // when
        treatmentService.startTreatment(1L);
        treatmentService.cancelTreatment(7L, 1L, "사유");

        // then
        verify(treatmentRepository, org.mockito.Mockito.times(2)).findByIdAndInttCdForUpdate(1L, "T001");
        verify(treatmentRepository, never()).findById(any());
    }

    @Test
    @DisplayName("없는 진료는 404이다")
    void missingTreatmentIsReportedAsNotFound() {
        // given
        lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(99L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException startThrown = assertThrows(NotFoundException.class, () -> treatmentService.startTreatment(99L));
        NotFoundException completeThrown = assertThrows(NotFoundException.class,
                () -> treatmentService.completeTreatment(7L, 99L, latest()));
        NotFoundException cancelThrown = assertThrows(NotFoundException.class, () -> treatmentService.cancelTreatment(7L, 99L, "사유"));

        // then
        assertNotNull(startThrown);
        assertNotNull(completeThrown);
        assertNotNull(cancelThrown);
    }

    @Test
    @DisplayName("다른 기관의 진료는 조회되지 않아 404이고 상태가 바뀌지 않는다")
    void treatmentOfOtherInstitutionIsNotFoundAndStateIsUnchanged() {
        // given
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");
        org.mockito.Mockito.lenient().when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "T002")).thenReturn(Optional.empty());

        // when
        NotFoundException startThrown = assertThrows(NotFoundException.class, () -> treatmentService.startTreatment(1L));
        NotFoundException completeThrown = assertThrows(NotFoundException.class, () -> treatmentService.completeTreatment(7L, 1L, latest()));
        NotFoundException cancelThrown = assertThrows(NotFoundException.class, () -> treatmentService.cancelTreatment(7L, 1L, "사유"));

        // then
        assertNotNull(startThrown);
        assertNotNull(completeThrown);
        assertNotNull(cancelThrown);
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 잠금 조회 전에 403이다")
    void missingCurrentInstitutionIsForbiddenEvenForAdminBeforeLockingLookup() {
        // given
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setAdmin(true);

        // when
        com.sleekydz86.core.common.exception.custom.ForbiddenException startThrown = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.startTreatment(1L));
        com.sleekydz86.core.common.exception.custom.ForbiddenException completeThrown = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.completeTreatment(7L, 1L, latest()));
        com.sleekydz86.core.common.exception.custom.ForbiddenException cancelThrown = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> treatmentService.cancelTreatment(7L, 1L, "사유"));

        // then
        assertNotNull(startThrown);
        assertNotNull(completeThrown);
        assertNotNull(cancelThrown);
        verify(treatmentRepository, never()).findByIdAndInttCdForUpdate(any(), any());
    }

    @Test
    @DisplayName("담당 의사가 없는 진료는 완료할 수 없고 상태도 바뀌지 않는다")
    void treatmentWithoutDoctorCannotBeCompleted() {
        // given
        ReflectionTestUtils.setField(treatment, "treatmentDoc", null);
        treatmentService.startTreatment(1L);

        // when
        BusinessException thrown = assertThrows(BusinessException.class,
                () -> treatmentService.completeTreatment(7L, 1L, latest()));

        // then
        assertEquals("담당 의사가 없는 진료는 완료할 수 없습니다.", thrown.getMessage());
        assertEquals(TreatmentStatus.IN_PROGRESS, treatment.getTreatmentStatus());
    }

    @Test
    @DisplayName("완료 알림은 커밋 전에는 보내지 않고 커밋 뒤에만 보낸다")
    void completionNotificationIsSentOnlyAfterCommit() {
        // given
        Runnable notification = mock(Runnable.class);
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(notification);
        treatmentService.startTreatment(1L);
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            // when
            treatmentService.completeTreatment(7L, 1L, latest());

            // then
            verify(notification, never()).run();
            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(notification, org.mockito.Mockito.times(1)).run();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("완료가 롤백되면 알림을 보내지 않는다")
    void completionNotificationIsNotSentWhenTransactionRollsBack() {
        // given
        Runnable notification = mock(Runnable.class);
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(notification);
        treatmentService.startTreatment(1L);
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            // when
            treatmentService.completeTreatment(7L, 1L, latest());
            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(
                            org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));

            // then
            verify(notification, never()).run();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("완료 이벤트에는 현재 기관 코드가 실린다")
    void completionEventCarriesCurrentInstitutionCode() {
        // given
        when(treatmentNotificationService.prepareTreatmentCompletedNotification(any())).thenReturn(() -> { });
        treatmentService.startTreatment(1L);
        org.mockito.ArgumentCaptor<com.sleekydz86.core.event.domain.TreatmentCompletedEvent> captor =
                org.mockito.ArgumentCaptor.forClass(com.sleekydz86.core.event.domain.TreatmentCompletedEvent.class);

        // when
        treatmentService.completeTreatment(7L, 1L, latest());

        // then
        verify(eventPublisher).publish(captor.capture());
        assertEquals("T001", captor.getValue().institutionCode());
    }

    @Test
    @DisplayName("같은 취소를 반복해도 이벤트는 한 번만 발행된다")
    void repeatedCancelPublishesEventOnlyOnce() {
        // given
        treatmentService.cancelTreatment(7L, 1L, "사유");

        // when
        BusinessException firstRepeat = assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(7L, 1L, "사유"));
        BusinessException secondRepeat = assertThrows(BusinessException.class, () -> treatmentService.cancelTreatment(7L, 1L, "사유"));

        // then
        assertNotNull(firstRepeat);
        assertNotNull(secondRepeat);
        verify(eventPublisher, org.mockito.Mockito.times(1)).publish(any());
        verify(treatmentRepository, org.mockito.Mockito.times(1)).save(any());
    }

    private static TreatmentCompleteRequest latest() {
        TreatmentCompleteRequest request = new TreatmentCompleteRequest();
        request.setRevisionNo(0);
        return request;
    }
}
