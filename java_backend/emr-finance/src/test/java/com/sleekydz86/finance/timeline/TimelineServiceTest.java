package com.sleekydz86.finance.timeline;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import java.time.LocalDateTime;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.finance.type.PaymentStatus;
import com.sleekydz86.finance.payment.entity.PaymentEntity;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimelineServiceTest {

    private PatientService patientService;
    private UserService userService;
    private AuditService auditService;
    private CheckInRepository checkInRepository;
    private ReservationRepository reservationRepository;
    private TreatmentRepository treatmentRepository;
    private PrescriptionRepository prescriptionRepository;
    private PaymentRepository paymentRepository;
    private DiagnosisCertificateRepository certificateRepository;
    private TimelineService service;

    @BeforeEach
    void setUp() {
        patientService = mock(PatientService.class);
        userService = mock(UserService.class);
        auditService = mock(AuditService.class);
        checkInRepository = mock(CheckInRepository.class);
        reservationRepository = mock(ReservationRepository.class);
        treatmentRepository = mock(TreatmentRepository.class);
        prescriptionRepository = mock(PrescriptionRepository.class);
        paymentRepository = mock(PaymentRepository.class);
        certificateRepository = mock(DiagnosisCertificateRepository.class);
        service = new TimelineService(patientService, userService, auditService, new com.sleekydz86.emrclinical.history.PatientHistoryQuery(checkInRepository, reservationRepository,
                treatmentRepository, prescriptionRepository), paymentRepository, new com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateQuery(certificateRepository));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        when(checkInRepository.findByPatientNoAndInttCd(anyLong(), anyString())).thenReturn(List.of());
        when(reservationRepository.findByPatientNoAndInttCd(anyLong(), anyString(), any())).thenReturn(Page.empty());
        when(treatmentRepository.findByPatientNoAndInttCd(anyLong(), anyString(), any())).thenReturn(Page.empty());
        when(prescriptionRepository.findByPatientNoAndInttCd(anyLong(), anyString(), any())).thenReturn(Page.empty());
        when(paymentRepository.findByPatientNoAndInttCd(anyLong(), anyString(), any())).thenReturn(Page.empty());
        when(certificateRepository.findByPatient_IdAndInttCd(anyLong(), anyString(), any())).thenReturn(Page.empty());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void asRole(RoleType role) {
        UserEntity user = mock(UserEntity.class);
        when(user.getRole()).thenReturn(role);
        when(userService.getUserById(1L)).thenReturn(user);
    }

    @Test
    @DisplayName("약사는 처방만 조회하고 다른 출처는 저장소도 부르지 않는다")
    void pharmacistSeesOnlyPrescriptionsAndOtherSourcesAreNotQueried() {
        // given
        asRole(RoleType.PHARMACIST);

        // when
        TimelinePage page = service.getTimeline(1L, 100L, null, null, null, 0, 20);

        // then
        assertEquals(EnumSet.of(TimelineType.PRESCRIPTION), page.allowedTypes());
        verify(prescriptionRepository).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(paymentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(treatmentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(certificateRepository, never()).findByPatient_IdAndInttCd(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("의무기록은 진료 처방 증명서만 현재 기관 코드로 조회하고 접수 예약 수납은 부르지 않는다")
    void medicalRecordsSeesTreatmentPrescriptionCertificateOnly() {
        // given
        asRole(RoleType.MEDICAL_RECORDS);

        // when
        TimelinePage page = service.getTimeline(1L, 100L, null, null, null, 0, 20);

        // then
        assertEquals(EnumSet.of(TimelineType.TREATMENT, TimelineType.PRESCRIPTION, TimelineType.CERTIFICATE), page.allowedTypes());
        verify(treatmentRepository).findByPatientNoAndInttCd(anyLong(), org.mockito.ArgumentMatchers.eq("T001"), any());
        verify(prescriptionRepository).findByPatientNoAndInttCd(anyLong(), org.mockito.ArgumentMatchers.eq("T001"), any());
        verify(certificateRepository).findByPatient_IdAndInttCd(anyLong(), org.mockito.ArgumentMatchers.eq("T001"), any());
        verify(checkInRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString());
        verify(reservationRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(paymentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("허용되지 않은 종류를 요청해도 조회하지 않고 건수에도 넣지 않는다")
    void requestedTypeNotAllowedIsNeitherQueriedNorCounted() {
        // given
        asRole(RoleType.NURSE);

        // when
        TimelinePage page = service.getTimeline(1L, 100L, null, null, Set.of(TimelineType.PAYMENT), 0, 20);

        // then
        assertEquals(0, page.total());
        verify(paymentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        assertTrue(!page.allowedTypes().contains(TimelineType.PAYMENT));
    }

    @Test
    @DisplayName("환자가 현재 기관에 없으면 404이고 어떤 이력도 조회하지 않는다")
    void throwsNotFoundAndQueriesNoHistoryWhenPatientNotInCurrentTenant() {
        // given
        asRole(RoleType.DOCTOR);
        when(patientService.getPatientInInstitution(100L)).thenThrow(new NotFoundException("환자를 찾을 수 없습니다."));

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.getTimeline(1L, 100L, null, null, null, 0, 20));

        // then
        assertNotNull(thrown);
        verify(treatmentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이다")
    void throwsForbiddenForAdminWithoutCurrentTenant() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.getTimeline(1L, 100L, null, null, null, 0, 20));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("조회는 현재 기관 코드로만 하고 조회 감사 기록을 남긴다")
    void queriesOnlyByCurrentTenantCodeAndWritesReadAuditLog() {
        // given
        asRole(RoleType.STAFF);

        // when
        service.getTimeline(1L, 100L, null, null, null, 0, 20);

        // then
        verify(checkInRepository).findByPatientNoAndInttCd(100L, "T001");
        verify(paymentRepository).findByPatientNoAndInttCd(anyLong(), org.mockito.ArgumentMatchers.eq("T001"), any());
        verify(auditService).logRead(1L, "PatientTimeline", "patient:100", null);
    }

    @Test
    @DisplayName("쪽 크기는 100으로 제한된다")
    void pageSizeIsCappedAtOneHundred() {
        // given
        asRole(RoleType.STAFF);

        // when
        int cappedSize = service.getTimeline(1L, 100L, null, null, null, -3, 9999).size();
        int normalizedPage = service.getTimeline(1L, 100L, null, null, null, -3, 20).page();

        // then
        assertEquals(100, cappedSize);
        assertEquals(0, normalizedPage);
    }

    @Test
    @DisplayName("수납 이력에는 금액 미확정 여부를 담고 상태 코드는 그대로 두며 다른 업무는 거짓이다")
    void paymentEventsCarryAmountUndecidedAndKeepStatusWhileOthersStayFalse() {
        // given
        asRole(RoleType.STAFF);
        PaymentEntity undecided = payment(11L, LocalDateTime.of(2026, 12, 20, 12, 0), true);
        PaymentEntity unpaid = payment(12L, LocalDateTime.of(2026, 12, 20, 11, 0), false);
        CheckInEntity checkIn = mock(CheckInEntity.class);
        when(checkIn.getCheckInDate()).thenReturn(LocalDateTime.of(2026, 12, 20, 9, 0));
        when(checkIn.getCheckInId()).thenReturn(5L);
        when(paymentRepository.findByPatientNoAndInttCd(anyLong(), anyString(), any()))
                .thenReturn(new PageImpl<>(List.of(undecided, unpaid)));
        when(checkInRepository.findByPatientNoAndInttCd(anyLong(), anyString())).thenReturn(List.of(checkIn));

        // when
        TimelinePage page = service.getTimeline(1L, 100L, null, null, null, 0, 20);

        // then
        assertEquals(List.of("11", "12", "5"), page.items().stream().map(TimelineEvent::refId).toList());
        assertEquals(List.of(true, false, false), page.items().stream().map(TimelineEvent::amountUndecided).toList());
        assertEquals(List.of("UNPAID", "UNPAID"), page.items().stream()
                .filter(event -> event.type() == TimelineType.PAYMENT)
                .map(TimelineEvent::status)
                .toList());
    }

    private PaymentEntity payment(Long paymentId, LocalDateTime paidOn, boolean amountUndecided) {
        PaymentEntity payment = mock(PaymentEntity.class);
        when(payment.getPaymentId()).thenReturn(paymentId);
        when(payment.getPaymentDate()).thenReturn(paidOn);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.UNPAID);
        when(payment.isAmountUndecided()).thenReturn(amountUndecided);
        return payment;
    }
}
