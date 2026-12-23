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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        org.mockito.Mockito.lenient().when(doctor.getId()).thenReturn(doctorId);
        org.mockito.Mockito.lenient().when(doctor.getName()).thenReturn("의사" + doctorId);
        PatientEntity patient = mock(PatientEntity.class);
        org.mockito.Mockito.lenient().when(patient.getPatientName()).thenReturn(patientName);
        TreatmentEntity t = TreatmentEntity.builder()
                .treatmentId(id).treatmentType(TreatmentType.OUTPATIENT).treatmentStatus(status)
                .treatmentDoc(doctor).patientEntity(patient).treatmentDept("내과")
                .treatmentDate(LocalDateTime.of(2026, 12, 21, 9, (int) id)).build();
        return t;
    }

    @Test
    @DisplayName("현재 기관만 조회하고 환자 이름은 가려서 보여준다")
    void waitingBoardShowsCurrentInstitutionWithMaskedPatientName() {
        // given
        org.mockito.Mockito.doReturn(List.of(treatment(1, TreatmentStatus.PENDING, 7, "홍길동"))).when(treatmentRepository).findWaitingByInstitution(eq("H001"), any(), any(), any());

        // when
        List<TreatmentWaitingResponse> board = treatmentService.getWaitingBoard();

        // then
        assertEquals("홍*동", board.get(0).patientDisplayName());
        assertEquals("대기", board.get(0).statusLabel());
        assertEquals("내과", board.get(0).departmentName());
    }

    @Test
    @DisplayName("대기 순번은 의사별로 접수 순서대로 매기고 진료 중은 순번이 없다")
    void waitingOrderIsAssignedPerDoctorAndInProgressHasNoOrder() {
        // given
        org.mockito.Mockito.doReturn(List.of(
                treatment(1, TreatmentStatus.IN_PROGRESS, 7, "김가나"),
                treatment(2, TreatmentStatus.PENDING, 7, "이다라"),
                treatment(3, TreatmentStatus.PENDING, 8, "박마바"),
                treatment(4, TreatmentStatus.PENDING, 7, "최사아"))).when(treatmentRepository).findWaitingByInstitution(eq("H001"), any(), any(), any());

        // when
        List<TreatmentWaitingResponse> board = treatmentService.getWaitingBoard();

        // then
        assertNull(board.get(0).waitingOrder());
        assertEquals("진료 중", board.get(0).statusLabel());
        assertEquals(1, board.get(1).waitingOrder());
        assertEquals(1, board.get(2).waitingOrder());
        assertEquals(2, board.get(3).waitingOrder());
    }

    @Test
    @DisplayName("응답에는 환자번호와 연락처 같은 식별 정보가 없다")
    void responseHasNoIdentifyingFieldsSuchAsPatientNumberOrContact() {
        // given
        // when
        List<String> fields = java.util.Arrays.stream(TreatmentWaitingResponse.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList();

        // then
        assertEquals(List.of("treatmentId", "doctorName", "departmentName", "status", "statusLabel",
                "patientDisplayName", "waitingOrder", "called", "calledAt", "registeredAt"), fields);
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 조회하지 않는다")
    void waitingBoardIsForbiddenWithoutCurrentInstitutionEvenForAdmin() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> treatmentService.getWaitingBoard());

        // then
        assertNotNull(thrown);
        verify(treatmentRepository, never()).findWaitingByInstitution(any(), any(), any(), any());
    }

    @Test
    @DisplayName("간호사는 대기 중인 진료를 호출하고 호출 표시가 보인다")
    void nurseCallsPendingTreatmentAndCalledFlagIsShown() {
        // given
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));
        when(treatmentRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        // when
        treatmentService.callPatient(1L, 99L, false);

        // then
        assertNotNull(pending.getCalledAt());
        when(treatmentRepository.findWaitingByInstitution(eq("H001"), any(), any(), any())).thenReturn(List.of(pending));
        assertEquals(true, treatmentService.getWaitingBoard().get(0).called());
    }

    @Test
    @DisplayName("의사는 본인 진료만 호출할 수 있다")
    void doctorCanCallOnlyOwnTreatment() {
        // given
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> treatmentService.callPatient(1L, 8L, true));

        // then
        assertNotNull(thrown);
        verify(treatmentRepository, never()).save(any());
        treatmentService.callPatient(1L, 7L, true);
        verify(treatmentRepository).save(pending);
    }

    @Test
    @DisplayName("진행 중이거나 끝난 진료는 호출할 수 없다")
    void callFailsForInProgressOrFinishedTreatment() {
        // given
        // when
        // then
        for (TreatmentStatus status : List.of(TreatmentStatus.IN_PROGRESS, TreatmentStatus.COMPLETED, TreatmentStatus.CANCELLED)) {
            TreatmentEntity t = treatment(1, status, 7, "홍길동");
            when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(t));
            assertThrows(com.sleekydz86.core.common.exception.custom.BusinessException.class,
                    () -> treatmentService.callPatient(1L, 7L, false));
        }
        verify(treatmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("다른 기관 진료는 호출할 수 없다")
    void callTreatmentOfOtherInstitutionIsNotFound() {
        // given
        when(treatmentRepository.findByIdAndInttCdForUpdate(5L, "H001")).thenReturn(java.util.Optional.empty());

        // when
        Exception thrown = assertThrows(com.sleekydz86.core.common.exception.custom.NotFoundException.class,
                () -> treatmentService.callPatient(5L, 7L, false));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("같은 진료를 다시 호출하면 호출 시각이 갱신되는 재호출이다")
    void callingSameTreatmentAgainIsRecallThatRefreshesCalledTime() {
        // given
        TreatmentEntity pending = treatment(1, TreatmentStatus.PENDING, 7, "홍길동");
        when(treatmentRepository.findByIdAndInttCdForUpdate(1L, "H001")).thenReturn(java.util.Optional.of(pending));
        when(treatmentRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        // when
        treatmentService.callPatient(1L, 7L, true);
        treatmentService.callPatient(1L, 7L, true);

        // then
        verify(treatmentRepository, org.mockito.Mockito.times(2)).save(pending);
    }

    @Test
    @DisplayName("호출하면 같은 기관 간호와 원무에게 알림을 한 번 요청한다")
    void callPublishesNotificationOnceToSameInstitutionStaff() {
        // given
        TreatmentEntity pending = mock(TreatmentEntity.class);
        when(pending.getTreatmentStatus()).thenReturn(TreatmentStatus.PENDING);
        when(treatmentRepository.findByIdAndInttCdForUpdate(7L, "H001")).thenReturn(java.util.Optional.of(pending));

        // when
        treatmentService.callPatient(7L, 8L, false);

        // then
        org.mockito.ArgumentCaptor<com.sleekydz86.domain.notification.service.NotificationDraft> captor =
                org.mockito.ArgumentCaptor.forClass(com.sleekydz86.domain.notification.service.NotificationDraft.class);
        verify(notificationPublisher).publish(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("H001", captor.getValue().inttCd());
        org.junit.jupiter.api.Assertions.assertTrue(captor.getValue().dedupeKey().startsWith("CALL:7:"));
        org.junit.jupiter.api.Assertions.assertFalse(captor.getValue().body().contains("홍"));
    }

    @Test
    @DisplayName("호출이 거절되면 알림을 요청하지 않는다")
    void rejectedCallDoesNotPublishNotification() {
        // given
        TreatmentEntity done = mock(TreatmentEntity.class);
        when(done.getTreatmentStatus()).thenReturn(TreatmentStatus.COMPLETED);
        when(treatmentRepository.findByIdAndInttCdForUpdate(7L, "H001")).thenReturn(java.util.Optional.of(done));

        // when
        Exception thrown = assertThrows(com.sleekydz86.core.common.exception.custom.BusinessException.class,
                () -> treatmentService.callPatient(7L, 8L, false));

        // then
        assertNotNull(thrown);
        verify(notificationPublisher, never()).publish(org.mockito.ArgumentMatchers.any());
    }
}
