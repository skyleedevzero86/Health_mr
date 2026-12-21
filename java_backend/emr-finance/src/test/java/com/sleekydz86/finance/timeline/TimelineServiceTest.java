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
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        service = new TimelineService(patientService, userService, auditService, checkInRepository, reservationRepository,
                treatmentRepository, prescriptionRepository, paymentRepository, certificateRepository);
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
    void 약사는_처방만_조회하고_다른_출처는_저장소도_부르지_않는다() {
        asRole(RoleType.PHARMACIST);

        TimelinePage page = service.getTimeline(1L, 100L, null, null, null, 0, 20);

        assertEquals(EnumSet.of(TimelineType.PRESCRIPTION), page.allowedTypes());
        verify(prescriptionRepository).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(paymentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(treatmentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(certificateRepository, never()).findByPatient_IdAndInttCd(anyLong(), anyString(), any());
    }

    @Test
    void 허용되지_않은_종류를_요청해도_조회하지_않고_건수에도_넣지_않는다() {
        asRole(RoleType.NURSE);

        TimelinePage page = service.getTimeline(1L, 100L, null, null, Set.of(TimelineType.PAYMENT), 0, 20);

        assertEquals(0, page.total());
        verify(paymentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        assertTrue(!page.allowedTypes().contains(TimelineType.PAYMENT));
    }

    @Test
    void 환자가_현재_기관에_없으면_404이고_어떤_이력도_조회하지_않는다() {
        asRole(RoleType.DOCTOR);
        when(patientService.getPatientInInstitution(100L)).thenThrow(new NotFoundException("환자를 찾을 수 없습니다."));

        assertThrows(NotFoundException.class, () -> service.getTimeline(1L, 100L, null, null, null, 0, 20));
        verify(treatmentRepository, never()).findByPatientNoAndInttCd(anyLong(), anyString(), any());
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.getTimeline(1L, 100L, null, null, null, 0, 20));
    }

    @Test
    void 조회는_현재_기관_코드로만_하고_조회_감사_기록을_남긴다() {
        asRole(RoleType.STAFF);

        service.getTimeline(1L, 100L, null, null, null, 0, 20);

        verify(checkInRepository).findByPatientNoAndInttCd(100L, "T001");
        verify(paymentRepository).findByPatientNoAndInttCd(anyLong(), org.mockito.ArgumentMatchers.eq("T001"), any());
        verify(auditService).logRead(1L, "PatientTimeline", "patient:100", null);
    }

    @Test
    void 쪽_크기는_100으로_제한된다() {
        asRole(RoleType.STAFF);

        assertEquals(100, service.getTimeline(1L, 100L, null, null, null, -3, 9999).size());
        assertEquals(0, service.getTimeline(1L, 100L, null, null, null, -3, 20).page());
    }
}
