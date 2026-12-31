package com.sleekydz86.fhir.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.security.masking.service.DataMaskingService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionItemRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.fhir.mapper.*;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import org.hl7.fhir.r4.model.Bundle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class FhirReadServiceTest {

    @BeforeEach
    void enterInstitution() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leaveInstitution() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("환자와 진료진 검색은 검색 묶음 결과를 반환한다")
    void patientAndPractitionerSearchReturnSearchsetBundles() {
        // given
        PatientRepository patients = mock(PatientRepository.class);
        UserRepository users = mock(UserRepository.class);
        PatientEntity patient = PatientEntity.builder().patientNo(PatientNumber.of(123L))
                .patientName("홍길동").patientGender("MALE").build();
        UserEntity doctor = UserEntity.builder().id(7L).role(RoleType.DOCTOR).name("김의사").build();
        when(patients.findByPatientNameContainingAndInttCd("홍", "T001")).thenReturn(List.of(patient));
        when(users.findMembersByRoleIn(List.of(RoleType.DOCTOR, RoleType.NURSE), "T001")).thenReturn(List.of(doctor));
        AuditService audit = mock(AuditService.class);
        FhirReadService service = new FhirReadService(
                patients, users, mock(TreatmentRepository.class), mock(ExaminationResultRepository.class),
                mock(DiagnosisCertificateRepository.class), mock(PrescriptionItemRepository.class),
                new PatientFhirMapper(), new PractitionerFhirMapper(), mock(EncounterFhirMapper.class),
                mock(ObservationFhirMapper.class), mock(ConditionFhirMapper.class),
                mock(MedicationRequestFhirMapper.class), new FhirContactMasking(new DataMaskingService()), audit);

        // when
        Bundle patientBundle = service.patients(5L, "홍", "확인");
        Bundle practitionerBundle = service.practitioners(5L, "김", null);

        // then
        verify(audit).logRead(5L, "Patient", "search:name", "확인");
        verify(audit).logRead(5L, "User", "search:name", null);
        assertThat(patientBundle.getType()).isEqualTo(Bundle.BundleType.SEARCHSET);
        assertThat(patientBundle.getTotal()).isEqualTo(1);
        assertThat(patientBundle.getEntryFirstRep().getResource().fhirType()).isEqualTo("Patient");
        assertThat(practitionerBundle.getType()).isEqualTo(Bundle.BundleType.SEARCHSET);
        assertThat(practitionerBundle.getTotal()).isEqualTo(1);
        assertThat(practitionerBundle.getEntryFirstRep().getResource().fhirType()).isEqualTo("Practitioner");
    }

    @Test
    @DisplayName("조회 기록을 남기지 못하면 환자 자료를 주지 않는다")
    void readFailsWhenRecordCannotBeSaved() {
        // given
        PatientRepository patients = mock(PatientRepository.class);
        PatientEntity patient = PatientEntity.builder().patientNo(PatientNumber.of(123L))
                .patientName("홍길동").patientGender("MALE").build();
        when(patients.findByPatientNoAndInttCd(123L, "T001")).thenReturn(java.util.Optional.of(patient));
        AuditService audit = mock(AuditService.class);
        doThrow(new IllegalStateException("기록 저장 실패")).when(audit).logRead(5L, "Patient", "123", null);
        FhirReadService service = new FhirReadService(
                patients, mock(UserRepository.class), mock(TreatmentRepository.class), mock(ExaminationResultRepository.class),
                mock(DiagnosisCertificateRepository.class), mock(PrescriptionItemRepository.class),
                new PatientFhirMapper(), new PractitionerFhirMapper(), mock(EncounterFhirMapper.class),
                mock(ObservationFhirMapper.class), mock(ConditionFhirMapper.class),
                mock(MedicationRequestFhirMapper.class), new FhirContactMasking(new DataMaskingService()), audit);

        // when & then
        assertThatThrownBy(() -> service.patient(5L, 123L, null)).isInstanceOf(IllegalStateException.class);
    }
}
