package com.sleekydz86.care.consent;

import java.util.Map;
import java.util.LinkedHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.assertj.core.api.SoftAssertions;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.care.consent.dto.ConsentResponse;
import com.sleekydz86.care.consent.dto.IssueRequest;
import com.sleekydz86.care.consent.service.ConsentPdfRenderer;
import com.sleekydz86.care.consent.service.ConsentService;
import com.sleekydz86.care.consent.service.ConsentTemplateService;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = ConsentReadAuditMySqlTest.Config.class)
@EnabledOnMySqlTarget
class ConsentReadAuditMySqlTest {

    private static final long PATIENT_NO = 1001L;
    private static final long ADMIN = 1L;
    private static final long DOCTOR = 2L;
    private static final long NURSE = 3L;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
    }

    @Configuration
    @EnableAutoConfiguration
    @EntityScan({"com.sleekydz86.care.consent.entity", "com.sleekydz86.core.audit.entity"})
    @EnableJpaRepositories({"com.sleekydz86.care.consent.repository", "com.sleekydz86.core.audit.repository"})
    @Import({ConsentService.class, ConsentTemplateService.class, ConsentPdfRenderer.class, AuditService.class})
    static class Config {

        @org.springframework.context.annotation.Bean
        com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper();
        }
    }

    @MockitoBean
    private com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository treatmentRepository;
    @MockitoBean
    private DocumentService documentService;
    @MockitoBean
    private PatientRepository patientRepository;
    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private com.sleekydz86.domain.institution.service.InstitutionService institutionService;

    @Autowired
    private ConsentService consentService;
    @Autowired
    private ConsentTemplateService templateService;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void enterHome() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientName()).thenReturn("홍길동");
        when(patientRepository.findByPatientNo(PATIENT_NO)).thenReturn(Optional.of(patient));
        when(patientRepository.findByPatientNoAndInttCd(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        when(patientRepository.findForNewRecord(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        UserEntity doctor = mock(UserEntity.class);
        when(doctor.getName()).thenReturn("김의사");
        when(userRepository.findById(anyLong())).thenReturn(Optional.of(doctor));
        jdbc.update("DELETE FROM audit_log");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM consent_templates", Long.class) == 0L) {
            templateService.importDefaults(ADMIN);
            jdbc.queryForList("SELECT template_id FROM consent_templates WHERE template_code = 'SURGERY'", Long.class)
                    .forEach(id -> templateService.publish(ADMIN, id));
        }
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("동의서 단건과 환자별 목록과 정정 이력 조회는 실제 MySQL에 읽기 감사를 한 줄씩 남긴다")
    void consentReadsPersistAuditRows() {
        // given
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "SURGERY"));

        // when
        consentService.get(NURSE, issued.consentId(), "확인");
        consentService.listByPatient(NURSE, PATIENT_NO, null);
        consentService.history(NURSE, issued.consentId(), null);

        // then
        List<String> targets = jdbc.queryForList(
                "SELECT entity_id FROM audit_log WHERE action_type = 'READ' AND user_id = ? ORDER BY id", String.class, NURSE);
        assertThat(targets).containsExactly(String.valueOf(issued.consentId()), "patient:" + PATIENT_NO,
                "history:" + issued.consentId());
    }

    private Map<String, ThrowingCallable> everyAccess(Long consentId) {
        Map<String, ThrowingCallable> calls = new LinkedHashMap<>();
        calls.put("단건", () -> consentService.get(NURSE, consentId, null));
        calls.put("환자별 목록", () -> consentService.listByPatient(NURSE, PATIENT_NO, null));
        calls.put("정정 이력", () -> consentService.history(NURSE, consentId, null));
        calls.put("문서", () -> consentService.pdf(NURSE, consentId, null));
        calls.put("발행", () -> consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "SURGERY")));
        calls.put("설명 기록", () -> consentService.recordExplanation(DOCTOR, consentId, null));
        calls.put("서명", () -> consentService.sign(NURSE, consentId, null));
        calls.put("확정", () -> consentService.confirm(DOCTOR, consentId));
        calls.put("정정", () -> consentService.correct(DOCTOR, consentId, "사유"));
        calls.put("정정 취소", () -> consentService.cancelCorrection(DOCTOR, consentId, "사유"));
        return calls;
    }

    @Test
    @DisplayName("다른 기관에서는 동의서의 모든 조회와 처리가 찾을 수 없음으로 끝나고 기록도 남지 않는다")
    void foreignInstitutionCannotReachConsent() {
        // given
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "SURGERY"));
        jdbc.update("DELETE FROM audit_log");
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T002"));
        TenantContext.setTenantId("T002");

        // when
        SoftAssertions softly = new SoftAssertions();
        everyAccess(issued.consentId()).forEach((name, call) ->
                softly.assertThat(catchThrowable(call)).as(name).isInstanceOf(NotFoundException.class));

        // then
        softly.assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class)).as("감사 줄 수").isZero();
        softly.assertThat(jdbc.queryForObject("SELECT status FROM consent_instances WHERE consent_id = ?", String.class,
                issued.consentId())).as("상태").isEqualTo("ISSUED");
        softly.assertAll();
    }

    @Test
    @DisplayName("관리자도 현재 기관이 확인되지 않으면 동의서의 모든 조회와 처리가 거부된다")
    void adminWithoutInstitutionIsRejected() {
        // given
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "SURGERY"));
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        SoftAssertions softly = new SoftAssertions();
        everyAccess(issued.consentId()).forEach((name, call) ->
                softly.assertThat(catchThrowable(call)).as(name).isInstanceOf(ForbiddenException.class));

        // then
        softly.assertAll();
    }
}
