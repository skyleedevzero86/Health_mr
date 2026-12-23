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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    @DisplayName("현재 기관의 환자에게 본인 명의 의사가 발급하면 기관 번호를 받는다")
    void issuesCertificateNumberWhenOwnDoctorIssuesForPatientOfCurrentTenant() {
        // given
        Long doctorId = 7L;

        // when
        DiagnosisCertificateEntity certificate = service.issue(doctorId, request);

        // then
        assertEquals("DC-20261221-0001", certificate.getCertificateNumber());
        verify(numberIssuer).issue(anyString(), any());
    }

    @Test
    @DisplayName("다른 기관의 환자는 404이고 번호를 쓰지 않는다")
    void issueThrowsNotFoundForPatientOfOtherTenantAndConsumesNoNumber() {
        // given
        when(patientRepository.findByPatientNoAndInttCd(100L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.issue(7L, request));

        // then
        assertNotNull(thrown);
        verify(numberIssuer, never()).issue(anyString(), any());
        verify(certificateRepository, never()).save(any());
    }

    @Test
    @DisplayName("의사가 아니면 403이다")
    void issueThrowsForbiddenWhenUserIsNotDoctor() {
        // given
        when(doctor.getRole()).thenReturn(RoleType.ADMIN);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.issue(7L, request));

        // then
        assertNotNull(thrown);
        verify(certificateRepository, never()).save(any());
    }

    @Test
    @DisplayName("다른 의사 명의로는 발급할 수 없다")
    void issueThrowsForbiddenWhenIssuingOnBehalfOfAnotherDoctor() {
        // given
        Long otherDoctorId = 8L;

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.issue(otherDoctorId, request));

        // then
        assertNotNull(thrown);
        verify(certificateRepository, never()).save(any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이다")
    void issueThrowsForbiddenForAdminWithoutCurrentTenant() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.issue(7L, request));

        // then
        assertNotNull(thrown);
        verify(numberIssuer, never()).issue(anyString(), any());
    }

    @Test
    @DisplayName("번호가 아닌 번호키 조회와 폐기도 현재 기관 조건으로만 찾는다")
    void findByIdAndRevokeLookUpOnlyWithinCurrentTenant() {
        // given
        when(certificateRepository.findByIdAndInttCd(5L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException findThrown = assertThrows(NotFoundException.class, () -> service.findById(5L));
        NotFoundException revokeThrown = assertThrows(NotFoundException.class, () -> service.revoke(7L, 5L, "발급 오류"));

        // then
        assertNotNull(findThrown);
        assertNotNull(revokeThrown);
        verify(certificateRepository, never()).findById(any());
        verify(certificateRepository).findByIdAndInttCdForUpdate(5L, "T001");
    }

    @Test
    @DisplayName("환자별과 의사별 목록은 현재 기관 조건을 넘긴다")
    void listByPatientAndByDoctorPassCurrentTenantCondition() {
        // given
        Long patientId = 100L;

        // when
        service.findByPatient(patientId, org.springframework.data.domain.Pageable.unpaged());
        service.findByDoctor(7L, org.springframework.data.domain.Pageable.unpaged());

        // then
        verify(certificateRepository).findByPatient_IdAndInttCd(100L, "T001", org.springframework.data.domain.Pageable.unpaged());
        verify(certificateRepository).findByDoctor_IdAndInttCd(7L, "T001", org.springframework.data.domain.Pageable.unpaged());
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 조회와 폐기가 403이다")
    void findAndRevokeThrowForbiddenForAdminWithoutCurrentTenant() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException findThrown = assertThrows(ForbiddenException.class, () -> service.findById(5L));
        ForbiddenException listThrown = assertThrows(ForbiddenException.class, () -> service.findByPatient(100L, org.springframework.data.domain.Pageable.unpaged()));
        ForbiddenException revokeThrown = assertThrows(ForbiddenException.class, () -> service.revoke(7L, 5L, "발급 오류"));

        // then
        assertNotNull(findThrown);
        assertNotNull(listThrown);
        assertNotNull(revokeThrown);
    }
}
