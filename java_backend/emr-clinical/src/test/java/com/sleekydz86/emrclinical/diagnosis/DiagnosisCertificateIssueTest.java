package com.sleekydz86.emrclinical.diagnosis;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.KcdCodeEntity;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateNumberIssuer;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import com.sleekydz86.emrclinical.diagnosis.service.KcdCodeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiagnosisCertificateIssueTest {

    private DiagnosisCertificateRepository certificateRepository;
    private KcdCodeService kcdCodeService;
    private PatientRepository patientRepository;
    private UserRepository userRepository;
    private DiagnosisCertificateNumberIssuer numberIssuer;
    private DiagnosisCertificateService service;
    private UserEntity doctor;
    private DiagnosisCertificateCreateRequest request;

    @BeforeEach
    void setUp() {
        certificateRepository = mock(DiagnosisCertificateRepository.class);
        kcdCodeService = mock(KcdCodeService.class);
        patientRepository = mock(PatientRepository.class);
        userRepository = mock(UserRepository.class);
        numberIssuer = mock(DiagnosisCertificateNumberIssuer.class);
        service = new DiagnosisCertificateService(certificateRepository, kcdCodeService, patientRepository,
                userRepository, mock(AuditService.class), numberIssuer);

        doctor = mock(UserEntity.class);
        when(doctor.getId()).thenReturn(7L);
        when(doctor.getRole()).thenReturn(RoleType.DOCTOR);
        when(userRepository.findById(7L)).thenReturn(Optional.of(doctor));
        when(patientRepository.findByPatientNoAndInttCd(100L, "T001")).thenReturn(Optional.of(mock(PatientEntity.class)));
        when(kcdCodeService.findByCode(anyString())).thenReturn(mock(KcdCodeEntity.class));
        when(numberIssuer.issue(anyString(), any())).thenReturn("DC-20261221-0001");
        when(certificateRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        request = new DiagnosisCertificateCreateRequest();
        ReflectionTestUtils.setField(request, "patientId", 100L);
        ReflectionTestUtils.setField(request, "doctorId", 7L);
        ReflectionTestUtils.setField(request, "kcdCode", "A00");
        ReflectionTestUtils.setField(request, "diagnosisName", "진단명");

        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void 현재_기관의_환자에게_본인_명의_의사가_발급하면_기관_번호를_받는다() {
        DiagnosisCertificateEntity certificate = service.issue(7L, request);

        assertEquals("DC-20261221-0001", certificate.getCertificateNumber());
        verify(numberIssuer).issue(anyString(), any());
    }

    @Test
    void 다른_기관의_환자는_404이고_번호를_쓰지_않는다() {
        when(patientRepository.findByPatientNoAndInttCd(100L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.issue(7L, request));
        verify(numberIssuer, never()).issue(anyString(), any());
        verify(certificateRepository, never()).save(any());
    }

    @Test
    void 의사가_아니면_403이다() {
        when(doctor.getRole()).thenReturn(RoleType.ADMIN);

        assertThrows(ForbiddenException.class, () -> service.issue(7L, request));
        verify(certificateRepository, never()).save(any());
    }

    @Test
    void 다른_의사_명의로는_발급할_수_없다() {
        assertThrows(ForbiddenException.class, () -> service.issue(8L, request));
        verify(certificateRepository, never()).save(any());
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.issue(7L, request));
        verify(numberIssuer, never()).issue(anyString(), any());
    }

    @Test
    void 번호가_아닌_번호키_조회와_폐기도_현재_기관_조건으로만_찾는다() {
        when(certificateRepository.findByIdAndInttCd(5L, "T001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.findById(5L));
        assertThrows(NotFoundException.class, () -> service.revoke(5L));
        verify(certificateRepository, never()).findById(any());
    }

    @Test
    void 환자별과_의사별_목록은_현재_기관_조건을_넘긴다() {
        service.findByPatient(100L, org.springframework.data.domain.Pageable.unpaged());
        service.findByDoctor(7L, org.springframework.data.domain.Pageable.unpaged());

        verify(certificateRepository).findByPatient_IdAndInttCd(100L, "T001", org.springframework.data.domain.Pageable.unpaged());
        verify(certificateRepository).findByDoctor_IdAndInttCd(7L, "T001", org.springframework.data.domain.Pageable.unpaged());
    }

    @Test
    void 현재_기관이_없으면_관리자도_조회와_폐기가_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.findById(5L));
        assertThrows(ForbiddenException.class, () -> service.findByPatient(100L, org.springframework.data.domain.Pageable.unpaged()));
        assertThrows(ForbiddenException.class, () -> service.revoke(5L));
    }
}
