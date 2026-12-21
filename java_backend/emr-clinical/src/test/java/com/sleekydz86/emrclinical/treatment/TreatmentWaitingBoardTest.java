package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentWaitingResponse;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TreatmentWaitingBoardTest {

    @Mock TreatmentRepository treatmentRepository;
    @Mock com.sleekydz86.domain.notification.service.NotificationPublisher notificationPublisher;
    @InjectMocks TreatmentService treatmentService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("H001"));
        TenantContext.setTenantId("H001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private TreatmentEntity treatment(long id, TreatmentStatus status, long doctorId, String patientName) {
        UserEntity doctor = mock(UserEntity.class);
        when(doctor.getId()).thenReturn(doctorId);
        when(doctor.getName()).thenReturn("의사" + doctorId);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientName()).thenReturn(patientName);
        TreatmentEntity t = TreatmentEntity.builder()
                .treatmentId(id).treatmentType(TreatmentType.OUTPATIENT).treatmentStatus(status)
                .treatmentDoc(doctor).patientEntity(patient).treatmentDept("내과")
                .treatmentDate(LocalDateTime.of(2026, 12, 21, 9, (int) id)).build();
        return t;
    }

    @Test
    void 현재_기관만_조회하고_환자_이름은_가려서_보여준다() {
        when(treatmentRepository.findWaitingByInstitution(eq("H001"), any(), any(), any()))
                .thenReturn(List.of(treatment(1, TreatmentStatus.PENDING, 7, "홍길동")));

        List<TreatmentWaitingResponse> board = treatmentService.getWaitingBoard();

        assertEquals("홍*동", board.get(0).patientDisplayName());
        assertEquals("대기", board.get(0).statusLabel());
        assertEquals("내과", board.get(0).departmentName());
    }

    @Test
    void 대기_순번은_의사별로_접수_순서대로_매기고_진료_중은_순번이_없다() {
        when(treatmentRepository.findWaitingByInstitution(eq("H001"), any(), any(), any())).thenReturn(List.of(
                treatment(1, TreatmentStatus.IN_PROGRESS, 7, "김가나"),
                treatment(2, TreatmentStatus.PENDING, 7, "이다라"),
                treatment(3, TreatmentStatus.PENDING, 8, "박마바"),
                treatment(4, TreatmentStatus.PENDING, 7, "최사아")));

        List<TreatmentWaitingResponse> board = treatmentService.getWaitingBoard();

        assertNull(board.get(0).waitingOrder());
        assertEquals("진료 중", board.get(0).statusLabel());
        assertEquals(1, board.get(1).waitingOrder());
        assertEquals(1, board.get(2).waitingOrder());
        assertEquals(2, board.get(3).waitingOrder());
    }

    @Test
    void 응답에는_환자번호와_연락처_같은_식별_정보가_없다() {
        List<String> fields = java.util.Arrays.stream(TreatmentWaitingResponse.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList();

        assertEquals(List.of("treatmentId", "doctorName", "departmentName", "status", "statusLabel",
                "patientDisplayName", "waitingOrder", "called", "calledAt", "registeredAt"), fields);
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이고_조회하지_않는다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> treatmentService.getWaitingBoard());
        verify(treatmentRepository, never()).findWaitingByInstitution(any(), any(), any(), any());
    }

    @Test
    void 간호사는_대기_중인_진료를_호출하고_호출_표시가_보인다() {
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));
        when(treatmentRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        treatmentService.callPatient(1L, 99L, false);

        org.junit.jupiter.api.Assertions.assertNotNull(pending.getCalledAt());
        when(treatmentRepository.findWaitingByInstitution(eq("H001"), any(), any(), any())).thenReturn(List.of(pending));
        assertEquals(true, treatmentService.getWaitingBoard().get(0).called());
    }

    @Test
    void 의사는_본인_진료만_호출할_수_있다() {
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));

        assertThrows(ForbiddenException.class, () -> treatmentService.callPatient(1L, 8L, true));
        verify(treatmentRepository, never()).save(any());
        treatmentService.callPatient(1L, 7L, true);
        verify(treatmentRepository).save(pending);
    }

    @Test
    void 진행_중이거나_끝난_진료는_호출할_수_없다() {
        for (TreatmentStatus status : List.of(TreatmentStatus.IN_PROGRESS, TreatmentStatus.COMPLETED, TreatmentStatus.CANCELLED)) {
            TreatmentEntity t = treatment(1, status, 7, "홍길동");
            when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(t));
            assertThrows(com.sleekydz86.core.common.exception.custom.BusinessException.class,
                    () -> treatmentService.callPatient(1L, 7L, false));
        }
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    void 다른_기관_진료는_호출할_수_없다() {
        when(treatmentRepository.findByIdAndInttCdForUpdate(5L, "H001")).thenReturn(java.util.Optional.empty());

        assertThrows(com.sleekydz86.core.common.exception.custom.NotFoundException.class,
                () -> treatmentService.callPatient(5L, 7L, false));
    }

    @Test
    void 같은_진료를_다시_호출하면_호출_시각이_갱신되는_재호출이다() {
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));
        when(treatmentRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        treatmentService.callPatient(1L, 7L, true);
        treatmentService.callPatient(1L, 7L, true);

        verify(treatmentRepository, org.mockito.Mockito.times(2)).save(pending);
    }

    @Test
    void 호출하면_같은_기관_간호와_원무에게_알림을_한_번_요청한다() {
        TreatmentEntity pending = mock(TreatmentEntity.class);
        when(pending.getTreatmentStatus()).thenReturn(TreatmentStatus.PENDING);
        when(treatmentRepository.findByIdAndInttCdForUpdate(7L, "H001")).thenReturn(java.util.Optional.of(pending));

        treatmentService.callPatient(7L, 8L, false);

        org.mockito.ArgumentCaptor<com.sleekydz86.domain.notification.service.NotificationDraft> captor =
                org.mockito.ArgumentCaptor.forClass(com.sleekydz86.domain.notification.service.NotificationDraft.class);
        verify(notificationPublisher).publish(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("H001", captor.getValue().inttCd());
        org.junit.jupiter.api.Assertions.assertTrue(captor.getValue().dedupeKey().startsWith("CALL:7:"));
        org.junit.jupiter.api.Assertions.assertFalse(captor.getValue().body().contains("홍"));
    }

    @Test
    void 호출이_거절되면_알림을_요청하지_않는다() {
        TreatmentEntity done = mock(TreatmentEntity.class);
        when(done.getTreatmentStatus()).thenReturn(TreatmentStatus.COMPLETED);
        when(treatmentRepository.findByIdAndInttCdForUpdate(7L, "H001")).thenReturn(java.util.Optional.of(done));

        assertThrows(com.sleekydz86.core.common.exception.custom.BusinessException.class,
                () -> treatmentService.callPatient(7L, 8L, false));
        verify(notificationPublisher, never()).publish(org.mockito.ArgumentMatchers.any());
    }
}
