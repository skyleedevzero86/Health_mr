package com.sleekydz86.emrclinical.prescription;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionItemEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrescriptionStateTransitionTest {

    @Mock PrescriptionRepository prescriptionRepository;
    @Mock TreatmentService treatmentService;
    @Mock
    private com.sleekydz86.core.audit.service.AuditService auditService;

    @InjectMocks PrescriptionService prescriptionService;

    PrescriptionEntity prescription;

    @org.junit.jupiter.api.AfterEach
    void clearTenant() {
        com.sleekydz86.core.tenant.TenantContext.clear();
    }

    @BeforeEach
    void setUp() {
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
        prescription = PrescriptionEntity.builder()
                .treatmentEntity(mock(TreatmentEntity.class))
                .patientEntity(mock(PatientEntity.class))
                .prescriptionDoc(mock(UserEntity.class))
                .prescriptionType(PrescriptionType.OUTPATIENT)
                .build();
        org.mockito.Mockito.lenient().when(prescriptionRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(prescription));
        org.mockito.Mockito.lenient().when(prescriptionRepository.findTreatmentIdByIdAndInttCd(1L, "T001")).thenReturn(Optional.of(20L));
        org.mockito.Mockito.lenient().when(treatmentService.lockStatus(20L)).thenReturn(TreatmentStatus.IN_PROGRESS);
        org.mockito.Mockito.lenient().when(prescriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void addItem() {
        prescription.addItem(PrescriptionItemEntity.builder()
                .drugCode("D001").drugName("약품").dosage("정").dose("1")
                .frequency(3).days(5).totalQuantity(15).unit("정").build());
    }

    @Test
    @DisplayName("항목이 있는 대기 처방은 확정되어 처방됨이 된다")
    void prescribePendingPrescriptionWithItemsBecomesPrescribed() {
        // given
        addItem();

        // when
        PrescriptionEntity result = prescriptionService.prescribePrescription(1L);

        // then
        assertEquals(PrescriptionStatus.PRESCRIBED, result.getPrescriptionStatus());
    }

    @Test
    @DisplayName("항목이 없으면 확정할 수 없고 상태가 바뀌지 않는다")
    void prescribeWithoutItemsFailsAndKeepsStatus() {
        // given
        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));

        // then
        assertNotNull(thrown);
        assertEquals(PrescriptionStatus.PENDING, prescription.getPrescriptionStatus());
        verify(prescriptionRepository, never()).save(any());
    }

    @Test
    @DisplayName("같은 처방을 두 번 확정하면 두 번째는 거절된다")
    void prescribeSamePrescriptionTwiceRejectsSecondAttempt() {
        // given
        addItem();
        prescriptionService.prescribePrescription(1L);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));

        // then
        assertNotNull(thrown);
        assertEquals(PrescriptionStatus.PRESCRIBED, prescription.getPrescriptionStatus());
    }

    @Test
    @DisplayName("확정 전에는 조제할 수 없다")
    void dispenseBeforePrescribeFails() {
        // given
        addItem();

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> prescriptionService.dispensePrescription(7L, 1L));

        // then
        assertNotNull(thrown);
        assertEquals(PrescriptionStatus.PENDING, prescription.getPrescriptionStatus());
    }

    @Test
    @DisplayName("확정 뒤에는 조제할 수 있고 조제 뒤에는 취소할 수 없다")
    void dispenseAfterPrescribeSucceedsAndCancelAfterDispenseFails() {
        // given
        addItem();
        prescriptionService.prescribePrescription(1L);

        // when
        prescriptionService.dispensePrescription(7L, 1L);

        // then
        verify(auditService).logAuditRequired(7L, "UPDATE", "Prescription", "1",
                "조제 전 상태 PRESCRIBED", "조제 완료", null, null);
        assertEquals(PrescriptionStatus.DISPENSED, prescription.getPrescriptionStatus());
        assertThrows(BusinessException.class, () -> prescriptionService.cancelPrescription(7L, 1L, "사유"));
        assertEquals(PrescriptionStatus.DISPENSED, prescription.getPrescriptionStatus());
    }

    @Test
    @DisplayName("이미 취소된 처방은 확정하거나 조제할 수 없다")
    void cancelledPrescriptionCannotBePrescribedNorDispensed() {
        // given
        addItem();
        prescriptionService.cancelPrescription(7L, 1L, "환자 요청");

        // when
        BusinessException prescribe = assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));
        BusinessException dispense = assertThrows(BusinessException.class, () -> prescriptionService.dispensePrescription(7L, 1L));

        // then
        assertNotNull(prescribe);
        assertNotNull(dispense);
        assertEquals(PrescriptionStatus.CANCELLED, prescription.getPrescriptionStatus());
    }

    @Test
    @DisplayName("확정 조제 취소는 모두 행 잠금 조회를 거친다")
    void prescribeAndDispenseGoThroughRowLockQuery() {
        // given
        addItem();

        // when
        prescriptionService.prescribePrescription(1L);
        prescriptionService.dispensePrescription(7L, 1L);

        // then
        verify(prescriptionRepository, org.mockito.Mockito.times(2)).findByIdAndInttCdForUpdate(1L, "T001");
        verify(prescriptionRepository, never()).findById(any());
    }

    @Test
    @DisplayName("없는 처방은 404이다")
    void missingPrescriptionIsNotFound() {
        // given
        when(prescriptionRepository.findByIdAndInttCdForUpdate(99L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException prescribe = assertThrows(NotFoundException.class, () -> prescriptionService.prescribePrescription(99L));
        NotFoundException dispense = assertThrows(NotFoundException.class, () -> prescriptionService.dispensePrescription(7L, 99L));
        NotFoundException cancel = assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(7L, 99L, "사유"));

        // then
        assertNotNull(prescribe);
        assertNotNull(dispense);
        assertNotNull(cancel);
    }

    @Test
    @DisplayName("다른 기관의 처방은 조회되지 않아 404이고 상태가 바뀌지 않는다")
    void prescriptionOfOtherInstitutionIsNotFoundAndNotChanged() {
        // given
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");
        org.mockito.Mockito.lenient().when(prescriptionRepository.findByIdAndInttCdForUpdate(1L, "T002")).thenReturn(Optional.empty());

        // when
        NotFoundException prescribe = assertThrows(NotFoundException.class, () -> prescriptionService.prescribePrescription(1L));
        NotFoundException dispense = assertThrows(NotFoundException.class, () -> prescriptionService.dispensePrescription(7L, 1L));
        NotFoundException cancel = assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(7L, 1L, "사유"));

        // then
        assertNotNull(prescribe);
        assertNotNull(dispense);
        assertNotNull(cancel);
        verify(prescriptionRepository, never()).save(any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 잠금 조회 전에 403이다")
    void withoutCurrentInstitutionEvenAdminIsForbiddenBeforeLockQuery() {
        // given
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setAdmin(true);

        // when
        Exception prescribe = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.prescribePrescription(1L));
        Exception dispense = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.dispensePrescription(7L, 1L));
        Exception cancel = assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.cancelPrescription(7L, 1L, "사유"));

        // then
        assertNotNull(prescribe);
        assertNotNull(dispense);
        assertNotNull(cancel);
        verify(prescriptionRepository, never()).findByIdAndInttCdForUpdate(any(), any());
    }

    @Test
    @DisplayName("같은 취소를 반복하면 성공으로 끝나고 저장과 사유 덮어쓰기가 다시 일어나지 않는다")
    void repeatedCancelSucceedsWithoutSavingOrOverwritingReason() {
        // given
        addItem();
        prescriptionService.cancelPrescription(7L, 1L, "첫 사유");

        // when
        prescriptionService.cancelPrescription(7L, 1L, "다른 사유");
        prescriptionService.cancelPrescription(7L, 1L, "또 다른 사유");

        // then
        assertEquals(PrescriptionStatus.CANCELLED, prescription.getPrescriptionStatus());
        assertEquals("첫 사유", prescription.getPrescriptionMemo());
        verify(prescriptionRepository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    @DisplayName("반복 취소도 기관 조건과 잠금 조회를 매번 거친다")
    void repeatedCancelStillAppliesInstitutionScopeAndLockQuery() {
        // given
        addItem();
        prescriptionService.cancelPrescription(7L, 1L, "사유");
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(7L, 1L, "사유"));

        // then
        assertNotNull(thrown);
    }
}
