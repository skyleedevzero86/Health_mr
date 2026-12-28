package com.sleekydz86.emrclinical;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PatientDuplicateReadTest {

    private final PatientRepository repository = mock(PatientRepository.class);
    private final AuditService auditService = mock(AuditService.class);
    private final PatientService service = new PatientService(repository, null, null, null, auditService, null);

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private PatientEntity patient(Long no, String name, LocalDate birth, String telHmac) {
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(no);
        when(patient.getPatientName()).thenReturn(name);
        when(patient.getPatientBirth()).thenReturn(birth);
        when(patient.getTelHmac()).thenReturn(telHmac);
        return patient;
    }

    @Test
    @DisplayName("같은 기관의 이름 또는 연락처가 같은 환자만 본인을 빼고 돌려주고 조회를 기록한다")
    void returnsCandidatesWithoutSelfAndAudits() {
        // given
        LocalDate birth = LocalDate.of(1980, 1, 1);
        PatientEntity self = patient(1L, "김하나", birth, "h1");
        PatientEntity sameName = patient(2L, "김하나", birth, "h2");
        PatientEntity samePhone = patient(3L, "이둘", null, "h1");
        when(repository.findByPatientNoAndInttCd(1L, "T001")).thenReturn(Optional.of(self));
        when(repository.findByPatientNameAndInttCd("김하나", "T001")).thenReturn(List.of(self, sameName));
        when(repository.findByTelHmacAndInttCd("h1", "T001")).thenReturn(List.of(self, samePhone));

        // when
        var result = service.readDuplicateCandidates(9L, 1L, null);

        // then
        assertThat(result).extracting("patientNo", "sameName", "sameBirth", "samePhone").containsExactly(
                org.assertj.core.groups.Tuple.tuple(2L, true, true, false),
                org.assertj.core.groups.Tuple.tuple(3L, false, false, true));
        verify(auditService).logRead(9L, "Patient", "duplicates:1", null);
    }
}
