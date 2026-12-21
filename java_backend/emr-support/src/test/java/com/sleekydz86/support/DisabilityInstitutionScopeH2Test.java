package com.sleekydz86.support;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.support.disability.dto.DisabilityRegisterRequest;
import com.sleekydz86.support.disability.dto.DisabilityResponse;
import com.sleekydz86.support.disability.dto.DisabilityUpdateRequest;
import com.sleekydz86.support.disability.service.DisabilityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class, properties = {
        "spring.datasource.mysql.jdbc-url=jdbc:h2:mem:emr_support_disability_scope;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=USER,VALUE,KEY,YEAR;INIT=CREATE DOMAIN IF NOT EXISTS \"TEXT\" AS CLOB\\\\;CREATE DOMAIN IF NOT EXISTS \"VARCHAR(500)\" AS VARCHAR(500)",
        "spring.datasource.mysql.url=jdbc:h2:mem:emr_support_disability_scope;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=USER,VALUE,KEY,YEAR;INIT=CREATE DOMAIN IF NOT EXISTS \"TEXT\" AS CLOB\\\\;CREATE DOMAIN IF NOT EXISTS \"VARCHAR(500)\" AS VARCHAR(500)"
})
@ActiveProfiles("test")
@Transactional
class DisabilityInstitutionScopeH2Test {

    private static final AtomicLong SEQ = new AtomicLong(910000);

    @Autowired DisabilityService disabilityService;
    @Autowired PatientRepository patientRepository;

    PatientEntity patientA;
    PatientEntity patientB;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        patientA = patient("T001");
        patientB = patient("T002");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void actAs(String institution) {
        TenantContext.clear();
        if (institution != null) {
            TenantContext.setTenantIds(List.of(institution));
            TenantContext.setTenantId(institution);
        }
    }

    private DisabilityRegisterRequest register(PatientEntity patient) {
        return new DisabilityRegisterRequest(patient.getPatientNo().getValue(), "2급", "지체", "Y", "휠체어");
    }

    @Test
    @DisplayName("같은 기관 환자의 장애 정보는 등록 조회 수정 삭제가 된다")
    void sameInstitutionWorks() {
        actAs("T001");

        disabilityService.registerDisability(register(patientA));
        DisabilityResponse read = disabilityService.readDisabilityByPatientNo(patientA.getPatientNo().getValue());
        disabilityService.updateDisability(patientA.getPatientNo().getValue(),
                new DisabilityUpdateRequest("1급", null, null, null));

        assertThat(read.getDisabilityGrade()).isEqualTo("2급");
        assertThat(disabilityService.readDisabilityByPatientNo(patientA.getPatientNo().getValue()).getDisabilityGrade()).isEqualTo("1급");
        assertThat(disabilityService.deleteDisability(patientA.getPatientNo().getValue())).isNotNull();
    }

    @Test
    @DisplayName("다른 기관 환자의 장애 정보는 등록 조회 수정 삭제 모두 404 이다")
    void otherInstitutionPatientIsHidden() {
        actAs("T002");
        disabilityService.registerDisability(register(patientB));
        Long otherNo = patientB.getPatientNo().getValue();

        actAs("T001");
        assertThatThrownBy(() -> disabilityService.registerDisability(register(patientB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> disabilityService.readDisabilityByPatientNo(otherNo)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> disabilityService.updateDisability(otherNo, new DisabilityUpdateRequest("1급", null, null, null)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> disabilityService.deleteDisability(otherNo)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> disabilityService.getDisabilityWithRecommendations(otherNo)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("전체 조회는 현재 기관 환자만 돌려준다")
    void readAllIsScoped() {
        actAs("T001");
        disabilityService.registerDisability(register(patientA));
        actAs("T002");
        disabilityService.registerDisability(register(patientB));

        actAs("T001");
        List<DisabilityResponse> all = disabilityService.readAllDisabilities();

        assertThat(all).hasSize(1);
        assertThat(all.get(0).getPatientNo()).isEqualTo(patientA.getPatientNo().getValue());
    }

    @Test
    @DisplayName("현재 기관이 없으면 장애 정보 접근은 403 이다")
    void noInstitutionIsForbidden() {
        actAs(null);

        assertThatThrownBy(() -> disabilityService.readAllDisabilities()).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> disabilityService.readDisabilityByPatientNo(patientA.getPatientNo().getValue()))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("관리자도 기관 우회 없이 현재 기관이 없으면 403 이다")
    void adminDoesNotBypass() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThatThrownBy(() -> disabilityService.readAllDisabilities()).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("장애 정보가 없는 같은 기관 환자는 404 이다")
    void missingDisabilityIs404() {
        actAs("T001");

        assertThatThrownBy(() -> disabilityService.readDisabilityByPatientNo(patientA.getPatientNo().getValue()))
                .isInstanceOf(NotFoundException.class);
    }

    private PatientEntity patient(String institution) {
        long seq = SEQ.getAndIncrement();
        PatientEntity entity = PatientEntity.builder()
                .patientNo(PatientNumber.of(seq))
                .patientName("환자" + seq)
                .patientRrn(ResidentRegistrationNumber.of("900101-1" + String.format("%06d", seq % 1000000)))
                .patientGender("M")
                .patientBirth(LocalDate.of(1990, 1, 1))
                .patientEmail(Email.of("dis-" + seq + "@example.com"))
                .patientTel(PhoneNumber.of("010-7300-" + String.format("%04d", seq % 10000)))
                .isForeign(false)
                .build();
        entity.setInttCd(institution);
        return patientRepository.saveAndFlush(entity);
    }
}
