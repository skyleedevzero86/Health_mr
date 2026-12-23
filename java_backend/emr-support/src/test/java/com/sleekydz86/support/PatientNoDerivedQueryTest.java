package com.sleekydz86.support;

import com.sleekydz86.emrclinical.prescription.repository.PrescriptionItemRepository;
import com.sleekydz86.support.disability.repository.DisabilityRepository;
import com.sleekydz86.support.doctortreatment.repository.DoctorTreatmentRepository;
import com.sleekydz86.support.examination.journal.repository.BloodBankRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationScheduleRepository;
import com.sleekydz86.support.examination.repository.ExaminationJournalRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class)
@ActiveProfiles("test")
class PatientNoDerivedQueryTest {

    @Autowired
    private PrescriptionItemRepository prescriptionItemRepository;

    @Autowired
    private DisabilityRepository disabilityRepository;

    @Autowired
    private DoctorTreatmentRepository doctorTreatmentRepository;

    @Autowired
    private BloodBankRepository bloodBankRepository;

    @Autowired
    private ExaminationResultRepository examinationResultRepository;

    @Autowired
    private ExaminationScheduleRepository examinationScheduleRepository;

    @Autowired
    private ExaminationJournalRepository examinationJournalRepository;

    @Test
    @DisplayName("환자 번호로 찾는 쿼리가 모두 인자 형식 오류 없이 SQL 실행 단계까지 간다")
    void patientNoQueriesAcceptLongArgument() {
        // given
        Long patientNo = 1L;
        Map<String, Callable<Object>> calls = new LinkedHashMap<>();
        calls.put("PrescriptionItemRepository.findByPrescriptionEntity_PatientEntity_PatientNo",
                () -> prescriptionItemRepository.findByPrescriptionEntity_PatientEntity_PatientNo(patientNo));
        calls.put("DisabilityRepository.findByPatientEntity_PatientNo",
                () -> disabilityRepository.findByPatientEntity_PatientNo(patientNo));
        calls.put("DoctorTreatmentRepository.findByPatientEntity_PatientNo",
                () -> doctorTreatmentRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, "T001"));
        calls.put("BloodBankRepository.findByPatientEntity_PatientNo",
                () -> bloodBankRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, "T001"));
        calls.put("ExaminationResultRepository.findByPatientEntity_PatientNo",
                () -> examinationResultRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, "T001"));
        calls.put("ExaminationScheduleRepository.findByPatientEntity_PatientNo",
                () -> examinationScheduleRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, "T001"));
        calls.put("ExaminationJournalRepository.findByPatientEntity_PatientNo",
                () -> examinationJournalRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, "T001"));
        List<String> failures = new ArrayList<>();

        // when
        calls.forEach((name, call) -> {
            try {
                call.call();
            } catch (Exception exception) {
                Throwable root = exception;
                while (root.getCause() != null) {
                    root = root.getCause();
                }
                if (!(root instanceof java.sql.SQLException)) {
                    failures.add(name + " -> " + root.getClass().getSimpleName() + ": " + root.getMessage());
                }
            }
        });

        // then
        assertThat(calls).hasSize(7);
        assertThat(failures).isEmpty();
    }
}
