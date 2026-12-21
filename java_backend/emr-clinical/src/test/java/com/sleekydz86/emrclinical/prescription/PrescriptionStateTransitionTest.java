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
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrescriptionStateTransitionTest {

    @Mock PrescriptionRepository prescriptionRepository;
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
        org.mockito.Mockito.lenient().when(prescriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void addItem() {
        prescription.addItem(PrescriptionItemEntity.builder()
                .drugCode("D001").drugName("약품").dosage("정").dose("1")
                .frequency(3).days(5).totalQuantity(15).unit("정").build());
    }

    @Test
    void 항목이_있는_대기_처방은_확정되어_처방됨이_된다() {
        addItem();

        PrescriptionEntity result = prescriptionService.prescribePrescription(1L);

        assertEquals(PrescriptionStatus.PRESCRIBED, result.getPrescriptionStatus());
    }

    @Test
    void 항목이_없으면_확정할_수_없고_상태가_바뀌지_않는다() {
        assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));

        assertEquals(PrescriptionStatus.PENDING, prescription.getPrescriptionStatus());
        verify(prescriptionRepository, never()).save(any());
    }

    @Test
    void 같은_처방을_두_번_확정하면_두_번째는_거절된다() {
        addItem();
        prescriptionService.prescribePrescription(1L);

        assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));
        assertEquals(PrescriptionStatus.PRESCRIBED, prescription.getPrescriptionStatus());
    }

    @Test
    void 확정_전에는_조제할_수_없다() {
        addItem();

        assertThrows(BusinessException.class, () -> prescriptionService.dispensePrescription(1L));
        assertEquals(PrescriptionStatus.PENDING, prescription.getPrescriptionStatus());
    }

    @Test
    void 확정_뒤에는_조제할_수_있고_조제_뒤에는_취소할_수_없다() {
        addItem();
        prescriptionService.prescribePrescription(1L);

        prescriptionService.dispensePrescription(1L);

        assertEquals(PrescriptionStatus.DISPENSED, prescription.getPrescriptionStatus());
        assertThrows(BusinessException.class, () -> prescriptionService.cancelPrescription(1L, "사유"));
        assertEquals(PrescriptionStatus.DISPENSED, prescription.getPrescriptionStatus());
    }

    @Test
    void 이미_취소된_처방은_확정하거나_조제할_수_없다() {
        addItem();
        prescriptionService.cancelPrescription(1L, "환자 요청");

        assertThrows(BusinessException.class, () -> prescriptionService.prescribePrescription(1L));
        assertThrows(BusinessException.class, () -> prescriptionService.dispensePrescription(1L));
        assertEquals(PrescriptionStatus.CANCELLED, prescription.getPrescriptionStatus());
    }

    @Test
    void 확정_조제_취소는_모두_행_잠금_조회를_거친다() {
        addItem();

        prescriptionService.prescribePrescription(1L);
        prescriptionService.dispensePrescription(1L);

        verify(prescriptionRepository, org.mockito.Mockito.times(2)).findByIdAndInttCdForUpdate(1L, "T001");
        verify(prescriptionRepository, never()).findById(any());
    }

    @Test
    void 없는_처방은_404이다() {
        when(prescriptionRepository.findByIdAndInttCdForUpdate(99L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> prescriptionService.prescribePrescription(99L));
        assertThrows(NotFoundException.class, () -> prescriptionService.dispensePrescription(99L));
        assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(99L, "사유"));
    }

    @Test
    void 다른_기관의_처방은_조회되지_않아_404이고_상태가_바뀌지_않는다() {
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");
        org.mockito.Mockito.lenient().when(prescriptionRepository.findByIdAndInttCdForUpdate(1L, "T002")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> prescriptionService.prescribePrescription(1L));
        assertThrows(NotFoundException.class, () -> prescriptionService.dispensePrescription(1L));
        assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(1L, "사유"));
        verify(prescriptionRepository, never()).save(any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_잠금_조회_전에_403이다() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setAdmin(true);

        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.prescribePrescription(1L));
        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.dispensePrescription(1L));
        assertThrows(com.sleekydz86.core.common.exception.custom.ForbiddenException.class, () -> prescriptionService.cancelPrescription(1L, "사유"));
        verify(prescriptionRepository, never()).findByIdAndInttCdForUpdate(any(), any());
    }

    @Test
    void 같은_취소를_반복하면_성공으로_끝나고_저장과_사유_덮어쓰기가_다시_일어나지_않는다() {
        addItem();
        prescriptionService.cancelPrescription(1L, "첫 사유");

        prescriptionService.cancelPrescription(1L, "다른 사유");
        prescriptionService.cancelPrescription(1L, "또 다른 사유");

        assertEquals(PrescriptionStatus.CANCELLED, prescription.getPrescriptionStatus());
        assertEquals("첫 사유", prescription.getPrescriptionMemo());
        verify(prescriptionRepository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    void 반복_취소도_기관_조건과_잠금_조회를_매번_거친다() {
        addItem();
        prescriptionService.cancelPrescription(1L, "사유");
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(java.util.List.of("T002"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T002");

        assertThrows(NotFoundException.class, () -> prescriptionService.cancelPrescription(1L, "사유"));
    }
}
