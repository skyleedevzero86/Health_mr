package com.sleekydz86.emrclinical;

import org.junit.jupiter.api.AfterEach;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentResponse;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.emergency.EmergencyTreatmentController;
import com.sleekydz86.emrclinical.treatment.emergency.EmergencyTreatmentEntity;
import com.sleekydz86.emrclinical.treatment.emergency.EmergencyTreatmentRepository;
import com.sleekydz86.emrclinical.treatment.inpatient.InTreatmentController;
import com.sleekydz86.emrclinical.treatment.inpatient.InTreatmentEntity;
import com.sleekydz86.emrclinical.treatment.inpatient.InTreatmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InpatientEmergencyReadAuditTest {

    private AuditService auditService;
    private InTreatmentRepository inRepository;
    private EmergencyTreatmentRepository emergencyRepository;
    private InTreatmentController inController;
    private EmergencyTreatmentController emergencyController;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        inRepository = mock(InTreatmentRepository.class);
        emergencyRepository = mock(EmergencyTreatmentRepository.class);
        TenantContext.setTenantId("T001");
        inController = new InTreatmentController(inRepository, auditService);
        emergencyController = new EmergencyTreatmentController(emergencyRepository, auditService);
    }

    private static TreatmentEntity treatment() {
        return TreatmentEntity.builder().treatmentId(5L).treatmentDoc(mock(UserEntity.class)).build();
    }

    private static InTreatmentEntity inpatient() {
        return InTreatmentEntity.builder().id(5L).treatmentId(treatment()).build();
    }

    private static EmergencyTreatmentEntity emergency() {
        return EmergencyTreatmentEntity.builder().id(5L).treatmentId(treatment()).build();
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("입원 진료를 진료 번호로 읽으면 기록이 한 줄 남는다")
    void inpatientDetailWritesOneRecord() {
        // given
        when(inRepository.findByTreatmentId_TreatmentIdAndInttCd(5L, "T001")).thenReturn(inpatient());

        // when
        ResponseEntity<TreatmentResponse> response = inController.getInTreatmentByTreatmentId(9L, 5L, "회진");

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "InTreatment", "5", "회진");
    }

    @Test
    @DisplayName("없는 입원 진료는 404이고 기록이 남지 않는다")
    void inpatientMissingWritesNoRecord() {
        // given
        when(inRepository.findByTreatmentId_TreatmentIdAndInttCd(7L, "T001")).thenReturn(null);

        // when
        ResponseEntity<TreatmentResponse> response = inController.getInTreatmentByTreatmentId(9L, 7L, null);

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("접수별 입원 진료를 읽으면 접수 기준으로 기록이 남는다")
    void inpatientByCheckInWritesOneRecord() {
        // given
        when(inRepository.findByCheckInEntity_CheckInIdAndInttCd(3L, "T001")).thenReturn(List.of(inpatient()));

        // when
        inController.getInTreatmentsByCheckInId(9L, 3L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "InTreatment", "checkin:3", null);
    }

    @Test
    @DisplayName("기록을 못 남기면 입원 진료를 돌려주지 않는다")
    void inpatientAuditFailureBlocksRead() {
        // given
        when(inRepository.findByTreatmentId_TreatmentIdAndInttCd(5L, "T001")).thenReturn(inpatient());
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = catchThrowable(() -> inController.getInTreatmentByTreatmentId(9L, 5L, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("응급 진료를 진료 번호로 읽으면 기록이 한 줄 남는다")
    void emergencyDetailWritesOneRecord() {
        // given
        when(emergencyRepository.findByTreatmentId_TreatmentIdAndInttCd(5L, "T001")).thenReturn(emergency());

        // when
        ResponseEntity<TreatmentResponse> response = emergencyController.getEmergencyTreatmentByTreatmentId(9L, 5L, null);

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(auditService, times(1)).logRead(9L, "EmergencyTreatment", "5", null);
    }

    @Test
    @DisplayName("없는 응급 진료는 404이고 기록이 남지 않는다")
    void emergencyMissingWritesNoRecord() {
        // given
        when(emergencyRepository.findByTreatmentId_TreatmentIdAndInttCd(7L, "T001")).thenReturn(null);

        // when
        ResponseEntity<TreatmentResponse> response = emergencyController.getEmergencyTreatmentByTreatmentId(9L, 7L, null);

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("접수별 응급 진료를 읽으면 접수 기준으로 기록이 남는다")
    void emergencyByCheckInWritesOneRecord() {
        // given
        when(emergencyRepository.findByCheckInEntity_CheckInIdAndInttCd(3L, "T001")).thenReturn(List.of(emergency()));

        // when
        emergencyController.getEmergencyTreatmentsByCheckInId(9L, 3L, null);

        // then
        verify(auditService, times(1)).logRead(9L, "EmergencyTreatment", "checkin:3", null);
    }
}
