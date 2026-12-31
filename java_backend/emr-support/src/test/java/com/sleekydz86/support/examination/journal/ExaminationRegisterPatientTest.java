package com.sleekydz86.support.examination.journal;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.journal.dto.BloodBankRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationScheduleRegisterRequest;
import com.sleekydz86.support.examination.journal.repository.BloodBankRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationScheduleRepository;
import com.sleekydz86.support.examination.journal.service.BloodBankService;
import com.sleekydz86.support.examination.journal.service.ExaminationJournalService;
import com.sleekydz86.support.examination.journal.service.ExaminationResultService;
import com.sleekydz86.support.examination.journal.service.ExaminationScheduleService;
import com.sleekydz86.support.examination.repository.ExaminationJournalRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExaminationRegisterPatientTest {

    private static final String HOME = "T001";
    private static final long EXAMINATION = 1L;
    private static final long EQUIPMENT = 2L;
    private static final long DOCTOR = 3L;
    private static final long TREATMENT = 50L;
    private static final long FOREIGN_TREATMENT = 60L;
    private static final long PATIENT_OF_TREATMENT = 10L;
    private static final long ANOTHER_PATIENT = 20L;

    private final ExaminationRepository examinationRepository = mock(ExaminationRepository.class);
    private final PatientRepository patientRepository = mock(PatientRepository.class);
    private final TreatmentRepository treatmentRepository = mock(TreatmentRepository.class);
    private final EquipmentRepository equipmentRepository = mock(EquipmentRepository.class);
    private final UserMembershipQuery members = mock(UserMembershipQuery.class);
    private final AuditService auditService = mock(AuditService.class);
    private final ExaminationScheduleRepository scheduleRepository = mock(ExaminationScheduleRepository.class);
    private final ExaminationJournalRepository journalRepository = mock(ExaminationJournalRepository.class);
    private final ExaminationResultRepository resultRepository = mock(ExaminationResultRepository.class);
    private final BloodBankRepository bloodBankRepository = mock(BloodBankRepository.class);
    private final List<Object> saved = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(HOME));
        TenantContext.setTenantId(HOME);
        ExaminationEntity examination = mock(ExaminationEntity.class);
        when(examination.getInttCd()).thenReturn(HOME);
        EquipmentEntity equipment = mock(EquipmentEntity.class);
        when(equipment.getInttCd()).thenReturn(HOME);
        UserEntity doctor = mock(UserEntity.class);
        PatientEntity patientOfTreatment = patient(PATIENT_OF_TREATMENT);
        PatientEntity anotherPatient = patient(ANOTHER_PATIENT);
        TreatmentEntity treatment = treatment(TREATMENT, HOME);
        TreatmentEntity foreignTreatment = treatment(FOREIGN_TREATMENT, "T002");
        when(examinationRepository.findByExaminationId(EXAMINATION)).thenReturn(Optional.of(examination));
        when(equipmentRepository.findByEquipmentId(EQUIPMENT)).thenReturn(Optional.of(equipment));
        when(members.requireActor(DOCTOR)).thenReturn(doctor);
        when(patientRepository.findByPatientNo(PATIENT_OF_TREATMENT)).thenReturn(Optional.of(patientOfTreatment));
        when(patientRepository.findByPatientNo(ANOTHER_PATIENT)).thenReturn(Optional.of(anotherPatient));
        when(treatmentRepository.findById(TREATMENT)).thenReturn(Optional.of(treatment));
        when(treatmentRepository.findById(FOREIGN_TREATMENT)).thenReturn(Optional.of(foreignTreatment));
        when(treatmentRepository.existsByIdAndInttCdAndPatientNo(TREATMENT, HOME, PATIENT_OF_TREATMENT)).thenReturn(true);
        Answer<Object> keep = call -> {
            saved.add(call.getArgument(0));
            return call.getArgument(0);
        };
        when(scheduleRepository.save(any())).thenAnswer(keep);
        when(journalRepository.save(any())).thenAnswer(keep);
        when(resultRepository.save(any())).thenAnswer(keep);
        when(bloodBankRepository.save(any())).thenAnswer(keep);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @ParameterizedTest(name = "{0} 등록은 환자가 진료의 환자와 다르면 거절하고 저장하지 않는다")
    @ValueSource(strings = {"검사 예정", "검사 일지", "검사 결과", "혈액은행"})
    void rejectsAnotherPatientBeforeSaving(String kind) {
        // given
        long patientNo = ANOTHER_PATIENT;

        // when
        // then
        assertThatThrownBy(() -> register(kind, patientNo, TREATMENT))
                .isInstanceOf(BusinessException.class)
                .hasMessage("검사 환자는 진료 환자와 같아야 합니다.");
        assertThat(saved).isEmpty();
    }

    @ParameterizedTest(name = "{0} 등록은 환자가 진료의 환자와 같으면 한 건 저장한다")
    @ValueSource(strings = {"검사 예정", "검사 일지", "검사 결과", "혈액은행"})
    void savesOnceForPatientOfTreatment(String kind) {
        // given
        long patientNo = PATIENT_OF_TREATMENT;

        // when
        register(kind, patientNo, TREATMENT);

        // then
        assertThat(saved).hasSize(1);
    }

    @ParameterizedTest(name = "{0} 등록은 다른 병원 진료이면 환자를 견주기 전에 찾을 수 없다고 답한다")
    @ValueSource(strings = {"검사 예정", "검사 일지", "검사 결과", "혈액은행"})
    void hidesTreatmentOfAnotherInstitution(String kind) {
        // given
        long treatmentId = FOREIGN_TREATMENT;

        // when
        // then
        assertThatThrownBy(() -> register(kind, PATIENT_OF_TREATMENT, treatmentId))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("진료 정보를 찾을 수 없습니다.");
        verify(treatmentRepository, never()).existsByIdAndInttCdAndPatientNo(any(), any(), any());
        assertThat(saved).isEmpty();
    }

    private void register(String kind, Long patientNo, Long treatmentId) {
        LocalDate day = LocalDate.now();
        LocalDateTime time = LocalDateTime.now();
        switch (kind) {
            case "검사 예정" -> new ExaminationScheduleService(scheduleRepository, examinationRepository, patientRepository,
                    treatmentRepository, members, auditService)
                    .registerSchedule(new ExaminationScheduleRegisterRequest(EXAMINATION, patientNo, treatmentId, DOCTOR, day));
            case "검사 일지" -> new ExaminationJournalService(journalRepository, examinationRepository, patientRepository,
                    treatmentRepository, members, equipmentRepository, auditService)
                    .registerJournal(new ExaminationJournalRegisterRequest(EXAMINATION, patientNo, treatmentId, DOCTOR, EQUIPMENT,
                            time, true, null));
            case "검사 결과" -> new ExaminationResultService(resultRepository, examinationRepository, patientRepository,
                    treatmentRepository, auditService, null)
                    .registerResult(new ExaminationResultRegisterRequest(EXAMINATION, patientNo, treatmentId, day, "정상", true, null));
            case "혈액은행" -> new BloodBankService(bloodBankRepository, examinationRepository, patientRepository,
                    treatmentRepository, members, auditService)
                    .registerBloodBank(new BloodBankRegisterRequest(EXAMINATION, patientNo, treatmentId, DOCTOR, time, "A"));
            default -> throw new IllegalArgumentException(kind);
        }
    }

    private static PatientEntity patient(long patientNo) {
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getInttCd()).thenReturn(HOME);
        when(patient.getPatientNo()).thenReturn(PatientNumber.of(patientNo));
        when(patient.getPatientNoValue()).thenReturn(patientNo);
        return patient;
    }

    private static TreatmentEntity treatment(long treatmentId, String institution) {
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(treatmentId);
        when(treatment.getInttCd()).thenReturn(institution);
        return treatment;
    }
}
