package com.sleekydz86.emrclinical;

import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.TreatmentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@Transactional
class TreatmentOwnershipQueryTest {

    private static final AtomicLong SEQ = new AtomicLong(9300001);

    @Autowired
    private TreatmentRepository treatmentRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    @DisplayName("진료 번호와 환자 번호가 짝이 맞을 때만 true이고 다른 환자나 없는 진료는 false이다")
    void ownershipQueryMatchesOnlyTheOwner() {
        // given
        UserEntity doctor = saveDoctor();
        PatientEntity owner = savePatient("소유환자");
        PatientEntity other = savePatient("다른환자");
        TreatmentEntity treatment = treatmentRepository.saveAndFlush(TreatmentEntity.builder()
                .patientEntity(owner)
                .treatmentDoc(doctor)
                .treatmentType(TreatmentType.OUTPATIENT)
                .build());
        Long treatmentId = treatment.getTreatmentId();
        Long ownerNo = owner.getPatientNo().getValue();
        Long otherNo = other.getPatientNo().getValue();

        // when
        boolean matches = treatmentRepository.existsByTreatmentIdAndPatientNo(treatmentId, ownerNo);
        boolean otherPatient = treatmentRepository.existsByTreatmentIdAndPatientNo(treatmentId, otherNo);
        boolean missingTreatment = treatmentRepository.existsByTreatmentIdAndPatientNo(treatmentId + 100000, ownerNo);

        // then
        assertThat(matches).isTrue();
        assertThat(otherPatient).isFalse();
        assertThat(missingTreatment).isFalse();
    }

    private PatientEntity savePatient(String name) {
        long seq = SEQ.getAndIncrement();
        return patientRepository.saveAndFlush(PatientEntity.builder()
                .patientNo(PatientNumber.of(seq))
                .patientName(name)
                .patientRrn(ResidentRegistrationNumber.of("900101-1" + String.format("%06d", seq % 1000000)))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("own-" + seq + "@example.com"))
                .patientTel(PhoneNumber.of("010-7000-" + String.format("%04d", seq % 10000)))
                .isForeign(false)
                .build());
    }

    private UserEntity saveDoctor() {
        long seq = SEQ.getAndIncrement();
        return userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("ownq" + seq))
                .password(Password.fromEncrypted("encoded-password"))
                .name("doctor-" + seq)
                .gender(Gender.MALE)
                .email(Email.of("ownq" + seq + "@example.com"))
                .telNum(PhoneNumber.of("010-7100-" + String.format("%04d", seq % 10000)))
                .build());
    }
}
