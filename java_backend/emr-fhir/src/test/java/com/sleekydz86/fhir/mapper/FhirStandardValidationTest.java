package com.sleekydz86.fhir.mapper;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ResultSeverityEnum;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionItemEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FhirStandardValidationTest {

    private static final FhirContext CONTEXT = FhirContext.forR4Cached();
    private static FhirValidator validator;

    private final PatientEntity patient = PatientEntity.builder().patientNo(PatientNumber.of(123L)).patientName("홍길동")
            .patientGender("FEMALE").patientBirth(LocalDate.of(1985, 3, 2)).build();
    private final UserEntity doctor = UserEntity.builder().id(7L).role(RoleType.DOCTOR).name("김의사").employeeNo("D-1007")
            .gender(Gender.FEMALE).build();
    private final FhirContact contact = new FhirContact("서울 종로구", "010-****-5678", "ho***@example.com");

    @BeforeAll
    static void prepareValidator() {
        ValidationSupportChain support = new ValidationSupportChain(CONTEXT.getValidationSupport(),
                new InMemoryTerminologyServerValidationSupport(CONTEXT), new CommonCodeSystemsTerminologyService(CONTEXT));
        validator = CONTEXT.newValidator().registerValidatorModule(new FhirInstanceValidator(support));
    }

    private static List<String> problems(Resource resource) {
        return validator.validateWithResult(CONTEXT.newJsonParser().encodeResourceToString(resource)).getMessages().stream()
                .filter(message -> message.getSeverity().ordinal() >= ResultSeverityEnum.ERROR.ordinal())
                .map(message -> resource.fhirType() + " " + message.getLocationString() + " " + message.getMessage())
                .toList();
    }

    private TreatmentEntity treatment(TreatmentType type, TreatmentStatus status) {
        return TreatmentEntity.builder().treatmentId(45L).patientEntity(patient).treatmentDoc(doctor).treatmentType(type)
                .treatmentStatus(status).treatmentDate(LocalDateTime.of(2026, 12, 1, 9, 30)).build();
    }

    private ExaminationResultEntity result(String name, LocalDateTime confirmedAt) {
        ExaminationEntity examination = ExaminationEntity.builder().examinationId(9L).examinationName(name)
                .examinationType("혈액").examinationLocation("2층 검사실").examinationPrice(1000L).build();
        return ExaminationResultEntity.builder().examinationResultId(88L).examinationEntity(examination).patientEntity(patient)
                .treatmentEntity(treatment(TreatmentType.OUTPATIENT, TreatmentStatus.COMPLETED)).examinationDate(LocalDate.of(2026, 12, 1))
                .examinationResult("13.2").examinationNormal(true).examinationNotes("공복 확인")
                .confirmedAt(confirmedAt).build();
    }

    private PrescriptionItemEntity item(PrescriptionStatus status, String dose) {
        PrescriptionEntity prescription = PrescriptionEntity.builder().prescriptionId(12L).patientEntity(patient)
                .treatmentEntity(treatment(TreatmentType.OUTPATIENT, TreatmentStatus.COMPLETED)).prescriptionDoc(doctor)
                .prescriptionType(PrescriptionType.OUTPATIENT).prescriptionStatus(status)
                .prescriptionDate(LocalDateTime.of(2026, 12, 1, 9, 50)).build();
        return PrescriptionItemEntity.builder().prescriptionItemId(99L).prescriptionEntity(prescription).drugCode("640000100")
                .drugName("타이레놀정").dosage("식후 30분").dose(dose).frequency(3).days(5).totalQuantity(15).unit("정").build();
    }

    @Test
    @DisplayName("검증기는 표준에 어긋난 자료를 실제로 잡아낸다")
    void validatorFindsBrokenResource() {
        // given
        Patient broken = new Patient();
        broken.addIdentifier().setSystem("urn:oid:kr-emr:patient-number").setValue("1");
        Observation withoutCode = new Observation();

        // when
        List<String> wrongSystem = problems(broken);
        List<String> missing = problems(withoutCode);

        // then
        assertThat(wrongSystem).isNotEmpty();
        assertThat(missing).isNotEmpty();
    }

    @Test
    @DisplayName("환자와 의료진과 진료와 검사와 처방의 모든 상태가 FHIR R4 표준 검증을 통과한다")
    void mappedResourcesFollowStandard() {
        // given
        List<Resource> resources = new ArrayList<>();
        resources.add(new PatientFhirMapper().toFhir(patient, contact));
        resources.add(new PractitionerFhirMapper().toFhir(doctor, contact));
        for (TreatmentType type : TreatmentType.values()) {
            for (TreatmentStatus status : TreatmentStatus.values()) {
                resources.add(new EncounterFhirMapper().toFhir(treatment(type, status)));
            }
        }
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 11, 0);
        for (String name : List.of("혈색소", "공복혈당", "소변 침사 현미경 검사")) {
            resources.add(new ObservationFhirMapper().toFhir(result(name, null)));
            resources.add(new ObservationFhirMapper().toFhir(result(name, at)));
        }
        for (PrescriptionStatus status : PrescriptionStatus.values()) {
            resources.add(new MedicationRequestFhirMapper().toFhir(item(status, "1정")));
            resources.add(new MedicationRequestFhirMapper().toFhir(item(status, "하루 두 알")));
        }

        // when
        List<String> problems = resources.stream().flatMap(resource -> problems(resource).stream()).distinct().toList();

        // then
        assertThat(problems).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"당화혈색소", "평균적혈구혈색소", "공복 혈당", "식후2시간혈당", "혈당강하제농도", "혈색소전기영동", "기초체온"})
    @DisplayName("이름이 표준 검사와 똑같지 않으면 다른 검사의 코드를 붙이지 않고 이름만 내보낸다")
    void similarNameDoesNotBorrowCodeOfAnotherTest(String name) {
        // given
        ExaminationResultEntity source = result(name, null);

        // when
        Observation observation = new ObservationFhirMapper().toFhir(source);

        // then
        assertThat(observation.getCode().getCoding()).isEmpty();
        assertThat(observation.getCode().getText()).isEqualTo(name);
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"혈당, 2345-7", "공복혈당, 1558-6", "혈색소, 718-7", "수축기혈압, 8480-6", "이완기혈압, 8462-4", "체온, 8310-5"})
    @DisplayName("이름이 똑같은 여섯 검사는 표준 검사 코드를 그대로 붙인다")
    void sameNameKeepsStandardCode(String name, String code) {
        // given
        ExaminationResultEntity source = result(name, null);

        // when
        Observation observation = new ObservationFhirMapper().toFhir(source);

        // then
        assertThat(observation.getCode().getCodingFirstRep().getCode()).isEqualTo(code);
        assertThat(observation.getCode().getCodingFirstRep().getSystem()).isEqualTo("http://loinc.org");
    }

    @Test
    @DisplayName("확정하지 않은 검사는 임시로 확정한 검사는 최종으로 내보낸다")
    void observationStatusFollowsResult() {
        // given
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 11, 0);
        ObservationFhirMapper mapper = new ObservationFhirMapper();

        // when
        List<Observation.ObservationStatus> statuses = List.of(mapper.toFhir(result("혈색소", null)).getStatus(),
                mapper.toFhir(result("혈색소", at)).getStatus());

        // then
        assertThat(statuses).containsExactly(Observation.ObservationStatus.PRELIMINARY,
                Observation.ObservationStatus.FINAL);
    }
}
