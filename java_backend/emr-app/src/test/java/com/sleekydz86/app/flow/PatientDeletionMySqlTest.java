package com.sleekydz86.app.flow;

import com.sleekydz86.care.consent.dto.IssueRequest;
import com.sleekydz86.care.consent.service.ConsentService;
import com.sleekydz86.care.consent.service.ConsentTemplateService;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class PatientDeletionMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String LINKED = "연결된 기록";
    private static final byte[] PDF = "%PDF-1.4\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    private ConsentService consentService;
    @Autowired
    private ConsentTemplateService templateService;
    @Autowired
    private DocumentService documentService;

    @BeforeEach
    void publishTemplate() {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM consent_templates WHERE template_code = 'SURGERY' AND status = 'PUBLISHED'", Long.class) == 0) {
            templateService.importDefaults(doctor());
            jdbc.queryForList("SELECT template_id FROM consent_templates WHERE template_code = 'SURGERY'", Long.class)
                    .forEach(id -> templateService.publish(doctor(), id));
        }
    }

    @Test
    @DisplayName("연결된 기록이 없는 환자는 지금처럼 지울 수 있다")
    void patientWithoutRecordsIsDeleted() {
        // given
        Long patientNo = patient();

        // when
        patientService.deletePatient(patientNo);

        // then
        assertThat(stored(patientNo)).isZero();
    }

    @Test
    @DisplayName("동의서만 있는 환자는 지울 수 없고 환자와 동의서가 남는다")
    void patientWithConsentIsKept() {
        // given
        Long patientNo = patient();
        consentService.issue(doctor(), new IssueRequest(patientNo, null, "SURGERY"));

        // when
        Throwable thrown = catchThrowable(() -> patientService.deletePatient(patientNo));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(LINKED);
        assertThat(stored(patientNo)).isEqualTo(1);
        assertThat(consents(patientNo)).isEqualTo(1);
    }

    @Test
    @DisplayName("의료 문서만 있는 환자는 지울 수 없고 환자와 문서가 남는다")
    void patientWithDocumentIsKept() {
        // given
        Long patientNo = patient();
        documentService.upload(patientNo, null, "REFERRAL", "application/pdf", PDF, doctor());

        // when
        Throwable thrown = catchThrowable(() -> patientService.deletePatient(patientNo));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(LINKED);
        assertThat(stored(patientNo)).isEqualTo(1);
        assertThat(documents(patientNo)).isEqualTo(1);
    }

    @Test
    @DisplayName("접수가 있는 환자는 중복 자료가 아니라 연결된 기록이 있다는 안내로 거절된다")
    void patientWithCheckInIsKept() {
        // given
        Long patientNo = patient();
        checkIn(patientNo);

        // when
        Throwable thrown = catchThrowable(() -> patientService.deletePatient(patientNo));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(LINKED);
        assertThat(stored(patientNo)).isEqualTo(1);
    }

    @Test
    @DisplayName("동의서가 저장되는 중에 들어온 환자 삭제는 기다렸다가 거절된다")
    void deletionWaitsForOpenConsent() throws Exception {
        // given
        Long doctor = doctor();
        Long patientNo = patient();

        // when
        Throwable thrown = whileOpen(() -> consentService.issue(doctor, new IssueRequest(patientNo, null, "SURGERY")),
                () -> patientService.deletePatient(patientNo));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(LINKED);
        assertThat(stored(patientNo)).isEqualTo(1);
        assertThat(consents(patientNo)).isEqualTo(1);
    }

    @Test
    @DisplayName("환자가 지워지는 중에 들어온 동의서와 문서는 기다렸다가 거절되고 주인 없는 기록이 남지 않는다")
    void recordsWaitForOpenDeletion() throws Exception {
        // given
        Long doctor = doctor();
        Long first = patient();
        Long second = patient();

        // when
        Throwable consent = whileOpen(() -> patientService.deletePatient(first),
                () -> consentService.issue(doctor, new IssueRequest(first, null, "SURGERY")));
        Throwable document = whileOpen(() -> patientService.deletePatient(second),
                () -> documentService.upload(second, null, "REFERRAL", "application/pdf", PDF, doctor));

        // then
        assertThat(consent).isInstanceOf(NotFoundException.class);
        assertThat(document).isInstanceOf(NotFoundException.class);
        assertThat(consents(first)).isZero();
        assertThat(documents(second)).isZero();
    }

    @Test
    @DisplayName("다른 병원의 환자는 찾을 수 없음으로 끝나고 지워지지 않는다")
    void otherInstitutionCannotDelete() {
        // given
        Long patientNo = patient();
        enter(OTHER);

        // when
        Throwable thrown = catchThrowable(() -> patientService.deletePatient(patientNo));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(stored(patientNo)).isEqualTo(1);
    }

    private Long stored(Long patientNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM patient WHERE patient_no = ?", Long.class, patientNo);
    }

    private Long consents(Long patientNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM consent_instances WHERE patient_no = ?", Long.class, patientNo);
    }

    private Long documents(Long patientNo) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM medical_documents WHERE patient_no = ?", Long.class, patientNo);
    }
}
