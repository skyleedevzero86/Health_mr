package com.sleekydz86.care.consent;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.care.consent.dto.CheckDef;
import com.sleekydz86.care.consent.dto.ConsentResponse;
import com.sleekydz86.care.consent.dto.ExplanationRequest;
import com.sleekydz86.care.consent.dto.IssueRequest;
import com.sleekydz86.care.consent.dto.SectionDef;
import com.sleekydz86.care.consent.dto.SignRequest;
import com.sleekydz86.care.consent.dto.StaffEntry;
import com.sleekydz86.care.consent.dto.TemplateRequest;
import com.sleekydz86.care.consent.dto.TemplateResponse;
import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import com.sleekydz86.care.consent.entity.ConsentStatus;
import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.consent.repository.ConsentSignatureRepository;
import com.sleekydz86.care.consent.repository.ConsentTemplateRepository;
import com.sleekydz86.care.consent.service.ConsentPdfRenderer;
import com.sleekydz86.care.consent.service.ConsentService;
import com.sleekydz86.care.consent.service.ConsentTemplateService;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = ConsentMySqlIntegrationTest.Config.class)
@EnabledOnMySqlTarget
class ConsentMySqlIntegrationTest {

    private static final long PATIENT_NO = 1001L;
    private static final long ADMIN = 1L;
    private static final long DOCTOR = 2L;
    private static final long NURSE = 3L;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("consent_test")
            .withUsername("test")
            .withPassword("test");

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
    @EntityScan("com.sleekydz86.care.consent.entity")
    @EnableJpaRepositories("com.sleekydz86.care.consent.repository")
    @Import({ConsentService.class, ConsentTemplateService.class, ConsentPdfRenderer.class})
    static class Config {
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

    @MockitoBean
    private AuditService auditService;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate tx;

    @Autowired
    private ConsentService consentService;

    @Autowired
    private ConsentTemplateService templateService;

    @Autowired
    private ConsentInstanceRepository instanceRepository;

    @Autowired
    private ConsentSignatureRepository signatureRepository;

    @Autowired
    private ConsentTemplateRepository templateRepository;

    private final List<byte[]> storedPdfs = new ArrayList<>();
    private final AtomicInteger documentSequence = new AtomicInteger();

    @BeforeEach
    void setUp() {
        signatureRepository.deleteAll();
        instanceRepository.deleteAll();
        templateRepository.deleteAll();
        storedPdfs.clear();
        documentSequence.set(0);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientName()).thenReturn("홍길동");
        enterInstitution();
        when(patientRepository.findByPatientNo(PATIENT_NO)).thenReturn(Optional.of(patient));
        when(patientRepository.findByPatientNoAndInttCd(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        when(patientRepository.findForNewRecord(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        UserEntity doctor = mock(UserEntity.class);
        when(doctor.getName()).thenReturn("김의사");
        when(userRepository.findById(anyLong())).thenReturn(Optional.of(doctor));
        when(documentService.upload(anyLong(), any(), anyString(), anyString(), any(), anyLong()))
                .thenAnswer(invocation -> {
                    byte[] content = invocation.getArgument(4);
                    storedPdfs.add(content);
                    MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", PATIENT_NO, null, "CONSENT_FORM", DOCTOR);
                    ReflectionTestUtils.setField(document, "documentId", 500L + documentSequence.incrementAndGet());
                    return DocumentVersionEntity.of(document, 1, sha256(content), "key", "application/pdf",
                            content.length, DOCTOR);
                });
        when(documentService.addCorrectedConsent(anyLong(), any(), anyLong()))
                .thenAnswer(invocation -> {
                    byte[] content = invocation.getArgument(1);
                    storedPdfs.add(content);
                    MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", PATIENT_NO, null, "CONSENT_FORM", DOCTOR);
                    ReflectionTestUtils.setField(document, "documentId", invocation.getArgument(0));
                    return DocumentVersionEntity.of(document, 2, sha256(content), "key2", "application/pdf",
                            content.length, DOCTOR);
                });
    }

    private static void enterInstitution() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of("T001"));
        com.sleekydz86.core.tenant.TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        com.sleekydz86.core.tenant.TenantContext.clear();
        signatureRepository.deleteAll();
        instanceRepository.deleteAll();
        templateRepository.deleteAll();
    }

    @Test
    @DisplayName("기본 양식 세 가지가 등록되고 같은 호출을 다시 해도 늘지 않는다")
    void defaultTemplatesAreImportedOnce() {
        // when
        List<String> first = templateService.importDefaults(ADMIN);
        List<String> second = templateService.importDefaults(ADMIN);

        // then
        assertThat(first).containsExactlyInAnyOrder("SURGERY", "ANESTHESIA", "BLOOD_TRANSFUSION");
        assertThat(second).isEmpty();
        assertThat(templateRepository.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("배포한 양식은 고칠 수 없고 개정하면 새 버전이 생기며 옛 동의서는 그대로이다")
    void publishedTemplateIsImmutableAndRevisionKeepsOldConsent() {
        // given
        TemplateResponse v1 = publishedTemplate("TEST_FORM", "첫 안내문");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // when
        assertThatThrownBy(() -> templateService.update(ADMIN, v1.templateId(), request("TEST_FORM", "고친 안내문")))
                .isInstanceOf(BusinessException.class);
        TemplateResponse v2 = templateService.revise(ADMIN, v1.templateId());
        templateService.update(ADMIN, v2.templateId(), request("TEST_FORM", "둘째 안내문"));
        templateService.publish(ADMIN, v2.templateId());

        // then
        assertThat(v2.version()).isEqualTo(2);
        assertThat(templateService.get(v1.templateId()).bodyText()).isEqualTo("첫 안내문");
        assertThat(instanceRepository.findById(issued.consentId()).orElseThrow().getTemplateVersion()).isEqualTo(1);
        ConsentResponse next = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));
        assertThat(next.templateVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("초안이 이미 있으면 개정을 또 만들 수 없다")
    void secondDraftIsRejected() {
        // given
        TemplateResponse v1 = publishedTemplate("TEST_FORM", "안내");
        templateService.revise(ADMIN, v1.templateId());

        // when then
        assertThatThrownBy(() -> templateService.revise(ADMIN, v1.templateId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("배포되지 않은 양식으로는 발행할 수 없다")
    void unpublishedTemplateCannotBeIssued() {
        // given
        templateService.create(ADMIN, request("TEST_FORM", "안내"));

        // when then
        assertThatThrownBy(() -> consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("설명이 비어 있으면 서명을 받을 수 없고 필수 확인을 빠뜨리면 거부된다")
    void missingItemsAreRejected() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // when then
        assertThatThrownBy(() -> consentService.sign(NURSE, issued.consentId(), signRequest(issued.consentId(), "SELF", null, true)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.recordExplanation(DOCTOR, issued.consentId(),
                new ExplanationRequest(Map.of("diagnosis", " "), List.of(staff()))))
                .isInstanceOf(ValidationException.class);
        consentService.recordExplanation(DOCTOR, issued.consentId(), explanation());
        assertThatThrownBy(() -> consentService.sign(NURSE, issued.consentId(), signRequest(issued.consentId(), "SELF", null, false)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> consentService.sign(NURSE, issued.consentId(), signRequest(issued.consentId(), "PROXY", " ", true)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, issued.consentId()))
                .isInstanceOf(BusinessException.class);
        assertThat(statusOf(issued.consentId())).isEqualTo(ConsentStatus.ISSUED);
    }

    @Test
    @DisplayName("PNG가 아닌 서명 이미지는 거부된다")
    void nonPngSignatureIsRejected() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));
        consentService.recordExplanation(DOCTOR, issued.consentId(), explanation());
        SignRequest bad = new SignRequest("SELF", "홍길동", null, Map.of("c1", true),
                Base64.getEncoder().encodeToString("not a png".getBytes(StandardCharsets.UTF_8)), shown(issued.consentId()));

        // when then
        assertThatThrownBy(() -> consentService.sign(NURSE, issued.consentId(), bad))
                .isInstanceOf(ValidationException.class);
        assertThat(signatureRepository.count()).isZero();
    }

    @Test
    @DisplayName("확정하면 PDF가 만들어지고 저장된 해시와 문서 번호가 동의서에 남는다")
    void confirmProducesPdfWithMatchingHash() throws Exception {
        // given
        ConsentResponse signed = signedConsent();

        // when
        ConsentResponse confirmed = consentService.confirm(DOCTOR, signed.consentId());

        // then
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(confirmed.confirmedBy()).isEqualTo(DOCTOR);
        assertThat(confirmed.documentId()).isEqualTo(501L);
        assertThat(storedPdfs).hasSize(1);
        assertThat(confirmed.pdfSha256()).isEqualTo(sha256(storedPdfs.get(0)));
        try (PDDocument pdf = Loader.loadPDF(storedPdfs.get(0))) {
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("홍길동").contains("김의사").contains("시험 양식");
            assertThat(text).doesNotContain("주민");
        }
    }

    @Test
    @DisplayName("기본 수술 양식으로 확정하면 병원 양식 문서가 만들어지고 병원 정보가 없으면 서명 상태로 되돌아간다")
    void surgeryFormMasksResidentNumber() throws Exception {
        // given
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientName()).thenReturn("홍길동");
        when(patient.getPatientGender()).thenReturn("M");
        when(patient.getPatientAddress()).thenReturn("서울특별시 영등포구 여의도 1");
        com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber withoutHyphen =
                mock(com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber.class);
        when(withoutHyphen.getValue()).thenReturn("9001011234567");
        when(patient.getPatientRrn()).thenReturn(withoutHyphen);
        when(patientRepository.findByPatientNoAndInttCd(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        when(patientRepository.findForNewRecord(PATIENT_NO, "T001")).thenReturn(Optional.of(patient));
        com.sleekydz86.domain.institution.entity.InstitutionEntity institution =
                mock(com.sleekydz86.domain.institution.entity.InstitutionEntity.class);
        when(institution.getInstitutionName()).thenReturn("한빛병원");
        when(institutionService.getInstitutionEntityByCode("T001"))
                .thenThrow(new com.sleekydz86.core.common.exception.custom.NotFoundException("기관을 찾을 수 없습니다."))
                .thenReturn(institution);
        templateService.importDefaults(ADMIN);
        TemplateResponse surgery = templateService.publish(ADMIN, templateService.list("SURGERY").get(0).templateId());
        Map<String, String> fields = new LinkedHashMap<>();
        surgery.sections().forEach(section -> fields.put(section.key(), "없음"));
        Map<String, Boolean> checks = new LinkedHashMap<>();
        surgery.checks().forEach(check -> checks.put(check.key(), true));
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "SURGERY"));
        consentService.recordExplanation(DOCTOR, issued.consentId(), new ExplanationRequest(fields, List.of(staff())));
        consentService.sign(NURSE, issued.consentId(), new SignRequest("SELF", "홍길동", null, checks,
                Base64.getEncoder().encodeToString(pngBytes()), shown(issued.consentId())));

        // when
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, issued.consentId()))
                .hasMessageContaining("기관을 찾을 수 없습니다");
        ConsentStatus afterFailure = statusOf(issued.consentId());
        ConsentResponse confirmed = consentService.confirm(DOCTOR, issued.consentId());

        // then
        assertThat(afterFailure).isEqualTo(ConsentStatus.SIGNED);
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        try (PDDocument pdf = Loader.loadPDF(storedPdfs.get(0))) {
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("수술동의서", "한빛병원", "900101-1******", "기왕력", "설명 기록",
                    "서울특별시 영등포구 ***");
            assertThat(text).doesNotContain("1234567").doesNotContain("여의도");
        }
    }

    @Test
    @DisplayName("같은 동의서를 동시에 확정해도 한 번만 처리된다")
    void concurrentConfirmCountsOnce() throws Exception {
        // given
        ConsentResponse signed = signedConsent();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                enterInstitution();
                start.await();
                try {
                    consentService.confirm(DOCTOR, signed.consentId());
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                success++;
            }
        }
        pool.shutdown();

        // then
        assertThat(success).isEqualTo(1);
        assertThat(storedPdfs).hasSize(1);
        verify(documentService, times(1)).upload(anyLong(), any(), anyString(), anyString(), any(), anyLong());
        assertThat(statusOf(signed.consentId())).isEqualTo(ConsentStatus.CONFIRMED);
    }

    @Test
    @DisplayName("같은 동의서에 동시에 서명해도 한 번만 저장된다")
    void concurrentSignCountsOnce() throws Exception {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));
        consentService.recordExplanation(DOCTOR, issued.consentId(), explanation());
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                enterInstitution();
                start.await();
                try {
                    consentService.sign(NURSE, issued.consentId(), signRequest(issued.consentId(), "SELF", null, true));
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                success++;
            }
        }
        pool.shutdown();

        // then
        assertThat(success).isEqualTo(1);
        assertThat(signatureRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("정정하면 새 문서 버전이 쌓이고 원본은 대체됨이 되며 이력이 남는다")
    void correctionKeepsHistory() {
        // given
        ConsentResponse signed = signedConsent();
        ConsentResponse original = consentService.confirm(DOCTOR, signed.consentId());

        // when
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "수술 부위 오기");
        assertThatThrownBy(() -> consentService.correct(DOCTOR, original.consentId(), "또 정정"))
                .isInstanceOf(BusinessException.class);
        consentService.recordExplanation(DOCTOR, correction.consentId(), explanation());
        consentService.sign(NURSE, correction.consentId(), signRequest(correction.consentId(), "SELF", null, true));
        ConsentResponse confirmed = consentService.confirm(DOCTOR, correction.consentId());
        List<ConsentResponse> history = consentService.history(DOCTOR, confirmed.consentId(), null);

        // then
        assertThat(statusOf(original.consentId())).isEqualTo(ConsentStatus.SUPERSEDED);
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(confirmed.documentId()).isEqualTo(original.documentId());
        assertThat(confirmed.correctsConsentId()).isEqualTo(original.consentId());
        assertThat(confirmed.correctionReason()).isEqualTo("수술 부위 오기");
        assertThat(storedPdfs).hasSize(2);
        assertThat(history).extracting(ConsentResponse::consentId)
                .containsExactly(original.consentId(), confirmed.consentId());
        verify(documentService).addCorrectedConsent(eq(original.documentId()), any(), eq(DOCTOR));
    }

    @Test
    @DisplayName("진료 번호가 해당 환자의 진료가 아니면 발행을 거부하고 맞으면 발행한다")
    void issueChecksTreatmentBelongsToPatient() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        when(treatmentRepository.existsByTreatmentIdAndPatientNo(500L, PATIENT_NO)).thenReturn(true);
        when(treatmentRepository.existsByTreatmentIdAndPatientNo(501L, PATIENT_NO)).thenReturn(false);

        // when
        ConsentResponse ok = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, 500L, "TEST_FORM"));
        long before = instanceRepository.count();

        // then
        assertThat(ok.treatmentId()).isEqualTo(500L);
        assertThatThrownBy(() -> consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, 501L, "TEST_FORM")))
                .isInstanceOf(ValidationException.class);
        assertThat(instanceRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("진료 번호 없이 발행하면 진료 대조를 하지 않는다")
    void issueWithoutTreatmentSkipsCheck() {
        // given
        publishedTemplate("TEST_FORM", "안내");

        // when
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // then
        assertThat(issued.treatmentId()).isNull();
        verify(treatmentRepository, never()).existsByTreatmentIdAndPatientNo(any(), any());
    }

    @Test
    @DisplayName("발행이나 서명 단계의 정정본은 취소할 수 있고 원본은 그대로이며 다시 정정할 수 있다")
    void correctionCanBeCancelledBeforeConfirm() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "수술 부위 오기");

        // when
        ConsentResponse cancelled = consentService.cancelCorrection(DOCTOR, correction.consentId(), "잘못 시작함");
        ConsentResponse second = consentService.correct(DOCTOR, original.consentId(), "다시 정정");

        // then
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(statusOf(original.consentId())).isEqualTo(ConsentStatus.CONFIRMED);
        assertThat(second.consentId()).isNotEqualTo(correction.consentId());
        assertThatThrownBy(() -> consentService.recordExplanation(DOCTOR, correction.consentId(), explanation()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("서명까지 끝난 정정본도 취소하면 확정할 수 없다")
    void signedCorrectionCancelledCannotBeConfirmed() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        consentService.recordExplanation(DOCTOR, correction.consentId(), explanation());
        consentService.sign(NURSE, correction.consentId(), signRequest(correction.consentId(), "SELF", null, true));

        // when
        consentService.cancelCorrection(DOCTOR, correction.consentId(), "철회");

        // then
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, correction.consentId()))
                .isInstanceOf(BusinessException.class);
        assertThat(statusOf(original.consentId())).isEqualTo(ConsentStatus.CONFIRMED);
    }

    @Test
    @DisplayName("정정본이 아닌 동의서와 확정된 정정본은 취소할 수 없고 사유가 없어도 거부한다")
    void cancelRejectsWrongTargets() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        consentService.recordExplanation(DOCTOR, correction.consentId(), explanation());
        consentService.sign(NURSE, correction.consentId(), signRequest(correction.consentId(), "SELF", null, true));
        ConsentResponse confirmedCorrection = consentService.confirm(DOCTOR, correction.consentId());

        // when then
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, original.consentId(), "사유"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, confirmedCorrection.consentId(), "사유"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, correction.consentId(), " "))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, 999999L, "사유"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("정정본을 취소하고 다시 정정해도 이력에 취소된 시도와 새 정정본이 모두 시간순으로 나온다")
    void historyShowsCancelledAttemptAndNewCorrection() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse first = consentService.correct(DOCTOR, original.consentId(), "첫 정정");
        consentService.cancelCorrection(DOCTOR, first.consentId(), "취소");
        ConsentResponse second = consentService.correct(DOCTOR, original.consentId(), "두 번째 정정");
        consentService.recordExplanation(DOCTOR, second.consentId(), explanation());
        consentService.sign(NURSE, second.consentId(), signRequest(second.consentId(), "SELF", null, true));
        ConsentResponse confirmed = consentService.confirm(DOCTOR, second.consentId());

        // when
        List<ConsentResponse> fromOriginal = consentService.history(DOCTOR, original.consentId(), null);
        List<ConsentResponse> fromCancelled = consentService.history(DOCTOR, first.consentId(), null);

        // then
        assertThat(fromOriginal).extracting(ConsentResponse::consentId)
                .containsExactly(original.consentId(), first.consentId(), confirmed.consentId());
        assertThat(fromOriginal).extracting(ConsentResponse::status)
                .containsExactly("SUPERSEDED", "CANCELLED", "CONFIRMED");
        assertThat(fromCancelled).extracting(ConsentResponse::consentId)
                .isEqualTo(fromOriginal.stream().map(ConsentResponse::consentId).toList());
    }

    @Test
    @DisplayName("취소된 정정본에는 설명 서명 확정 PDF가 모두 거부된다")
    void cancelledCorrectionRejectsEverything() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        consentService.cancelCorrection(DOCTOR, correction.consentId(), "취소");

        // when then
        assertThatThrownBy(() -> consentService.recordExplanation(DOCTOR, correction.consentId(), explanation()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.sign(NURSE, correction.consentId(), signRequest(correction.consentId(), "SELF", null, true)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, correction.consentId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.pdf(DOCTOR, correction.consentId(), null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, correction.consentId(), "또 취소"))
                .isInstanceOf(BusinessException.class);
        assertThat(signatureRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("취소의 감사 기록이 실패하면 상태 변경도 취소되어 정정본이 그대로 남는다")
    void cancelAuditFailureRollsBackStatus() {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        doThrow(new IllegalStateException("감사 저장 실패")).when(auditService)
                .logAuditRequired(eq(DOCTOR), eq("CONSENT_CORRECTION_CANCEL"), any(), any(), any(), any(), any(), any());

        // when
        assertThatThrownBy(() -> consentService.cancelCorrection(DOCTOR, correction.consentId(), "취소"))
                .isInstanceOf(IllegalStateException.class);

        // then
        assertThat(statusOf(correction.consentId())).isEqualTo(ConsentStatus.ISSUED);
    }

    @Test
    @DisplayName("저장소의 취소 조건 자체가 정정본이 아닌 동의서를 바꾸지 않는다")
    void repositoryCancelIgnoresNonCorrections() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // when
        Integer rows = tx.execute(status -> instanceRepository.cancelCorrection(issued.consentId()));

        // then
        assertThat(rows).isZero();
        assertThat(statusOf(issued.consentId())).isEqualTo(ConsentStatus.ISSUED);
    }

    @Test
    @DisplayName("같은 정정본을 동시에 취소하면 한 번만 성공하고 취소 기록도 한 건이다")
    void concurrentCancelSucceedsOnce() throws Exception {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        reset(auditService);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                enterInstitution();
                start.await();
                try {
                    consentService.cancelCorrection(DOCTOR, correction.consentId(), "동시 취소");
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                success++;
            }
        }
        pool.shutdown();

        // then
        assertThat(success).isEqualTo(1);
        assertThat(statusOf(correction.consentId())).isEqualTo(ConsentStatus.CANCELLED);
        verify(auditService, times(1)).logAuditRequired(eq(DOCTOR), eq("CONSENT_CORRECTION_CANCEL"), any(), any(),
                any(), any(), any(), any());
    }

    @Test
    @DisplayName("취소와 확정이 동시에 와도 하나만 이기고 확정이 이기면 취소는 거부된다")
    void cancelAndConfirmRaceHasSingleWinner() throws Exception {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        ConsentResponse correction = consentService.correct(DOCTOR, original.consentId(), "오기");
        consentService.recordExplanation(DOCTOR, correction.consentId(), explanation());
        consentService.sign(NURSE, correction.consentId(), signRequest(correction.consentId(), "SELF", null, true));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);

        // when
        Future<Boolean> cancel = pool.submit(() -> {
            enterInstitution();
            start.await();
            try {
                consentService.cancelCorrection(DOCTOR, correction.consentId(), "경쟁 취소");
                return true;
            } catch (BusinessException e) {
                return false;
            }
        });
        Future<Boolean> confirm = pool.submit(() -> {
            enterInstitution();
            start.await();
            try {
                consentService.confirm(DOCTOR, correction.consentId());
                return true;
            } catch (BusinessException e) {
                return false;
            }
        });
        start.countDown();
        boolean cancelled = cancel.get();
        boolean confirmed = confirm.get();
        pool.shutdown();

        // then
        assertThat(cancelled ^ confirmed).isTrue();
        ConsentStatus finalStatus = statusOf(correction.consentId());
        assertThat(finalStatus).isEqualTo(cancelled ? ConsentStatus.CANCELLED : ConsentStatus.CONFIRMED);
        assertThat(statusOf(original.consentId()))
                .isEqualTo(cancelled ? ConsentStatus.CONFIRMED : ConsentStatus.SUPERSEDED);
    }

    @Test
    @DisplayName("확정되지 않은 동의서는 정정할 수 없다")
    void unconfirmedCannotBeCorrected() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // when then
        assertThatThrownBy(() -> consentService.correct(DOCTOR, issued.consentId(), "사유"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("동의서를 조회하면 읽기 기록이 남는다")
    void readLeavesAuditTrail() {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));

        // when
        consentService.get(NURSE, issued.consentId(), "확인");
        consentService.listByPatient(NURSE, PATIENT_NO, null);

        // then
        ArgumentCaptor<String> entity = ArgumentCaptor.forClass(String.class);
        verify(auditService, times(2)).logRead(eq(NURSE), entity.capture(), anyString(), any());
        assertThat(entity.getAllValues()).containsOnly("CONSENT");
    }

    @Test
    @DisplayName("같은 원본을 동시에 정정해도 정정본은 하나만 만들어진다")
    void concurrentCorrectCreatesOnce() throws Exception {
        // given
        ConsentResponse original = consentService.confirm(DOCTOR, signedConsent().consentId());
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                enterInstitution();
                start.await();
                try {
                    consentService.correct(DOCTOR, original.consentId(), "동시 정정");
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                success++;
            }
        }
        pool.shutdown();

        // then
        assertThat(success).isEqualTo(1);
        assertThat(instanceRepository.findByCorrectsConsentIdOrderByConsentIdAsc(original.consentId())).hasSize(1);
    }

    @Test
    @DisplayName("문서 저장이 실패하면 확정이 서명 상태로 되돌아가고 다시 확정할 수 있다")
    void failedUploadRevertsConfirm() {
        // given
        ConsentResponse signed = signedConsent();
        org.mockito.Mockito.doThrow(new BusinessException("저장소 장애"))
                .doAnswer(invocation -> {
                    byte[] content = invocation.getArgument(4);
                    storedPdfs.add(content);
                    MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", PATIENT_NO, null, "CONSENT_FORM", DOCTOR);
                    ReflectionTestUtils.setField(document, "documentId", 900L);
                    return DocumentVersionEntity.of(document, 1, sha256(content), "key", "application/pdf",
                            content.length, DOCTOR);
                })
                .when(documentService).upload(anyLong(), any(), anyString(), anyString(), any(), anyLong());

        // when
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, signed.consentId()))
                .isInstanceOf(BusinessException.class);
        ConsentStatus afterFailure = statusOf(signed.consentId());
        ConsentResponse retried = consentService.confirm(DOCTOR, signed.consentId());

        // then
        assertThat(afterFailure).isEqualTo(ConsentStatus.SIGNED);
        assertThat(retried.status()).isEqualTo("CONFIRMED");
        assertThat(retried.documentId()).isEqualTo(900L);
    }

    @Test
    @DisplayName("확정한 문서는 저장된 버전 번호로 읽는다")
    void pdfReadsStoredVersion() {
        // given
        ConsentResponse confirmed = consentService.confirm(DOCTOR, signedConsent().consentId());

        // when
        consentService.pdf(NURSE, confirmed.consentId(), "확인");

        // then
        verify(documentService).read(eq(NURSE), eq(confirmed.documentId()), eq(1), any());
    }

    @Test
    @DisplayName("크기가 너무 큰 PNG는 디코딩 전에 거부된다")
    void oversizedDimensionsAreRejected() throws Exception {
        // given
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));
        consentService.recordExplanation(DOCTOR, issued.consentId(), explanation());
        java.awt.image.BufferedImage big = new java.awt.image.BufferedImage(3000, 100, java.awt.image.BufferedImage.TYPE_BYTE_BINARY);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(big, "png", out);
        SignRequest request = new SignRequest("SELF", "홍길동", null, Map.of("c1", true),
                Base64.getEncoder().encodeToString(out.toByteArray()), shown(issued.consentId()));

        // when then
        assertThatThrownBy(() -> consentService.sign(NURSE, issued.consentId(), request))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("쓰기 작업마다 필수 감사 기록이 남는다")
    void writesLeaveRequiredAudit() {
        // given when
        ConsentResponse confirmed = consentService.confirm(DOCTOR, signedConsent().consentId());
        consentService.correct(DOCTOR, confirmed.consentId(), "정정");

        // then
        ArgumentCaptor<String> actions = ArgumentCaptor.forClass(String.class);
        verify(auditService, org.mockito.Mockito.atLeast(7)).logAuditRequired(anyLong(), actions.capture(), anyString(),
                anyString(), any(), any(), any(), any());
        assertThat(actions.getAllValues()).contains("CONSENT_TEMPLATE_CREATE", "CONSENT_TEMPLATE_PUBLISH",
                "CONSENT_ISSUE", "CONSENT_EXPLAIN", "CONSENT_SIGN", "CONSENT_CONFIRM", "CONSENT_CORRECT");
    }

    @Test
    @DisplayName("확정 선점 뒤 멈춘 동의서는 시간이 지나면 다시 확정할 수 있다")
    void staleConfirmClaimIsReclaimed() {
        // given
        ConsentResponse signed = signedConsent();
        tx.executeWithoutResult(t -> instanceRepository.markConfirmed(signed.consentId(), DOCTOR,
                java.time.LocalDateTime.now().minusMinutes(10)));

        // when
        ConsentResponse confirmed = consentService.confirm(DOCTOR, signed.consentId());

        // then
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(confirmed.documentId()).isNotNull();
    }

    @Test
    @DisplayName("방금 선점한 확정은 다른 요청이 가로채지 못하고 문서 없는 동의서는 정정할 수 없다")
    void freshClaimIsNotReclaimedAndUndocumentedCannotBeCorrected() {
        // given
        ConsentResponse signed = signedConsent();
        tx.executeWithoutResult(t -> instanceRepository.markConfirmed(signed.consentId(), DOCTOR,
                java.time.LocalDateTime.now()));

        // when then
        assertThatThrownBy(() -> consentService.confirm(DOCTOR, signed.consentId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> consentService.correct(DOCTOR, signed.consentId(), "사유"))
                .isInstanceOf(BusinessException.class);
    }

    private ConsentResponse signedConsent() {
        publishedTemplate("TEST_FORM", "안내");
        ConsentResponse issued = consentService.issue(DOCTOR, new IssueRequest(PATIENT_NO, null, "TEST_FORM"));
        consentService.recordExplanation(DOCTOR, issued.consentId(), explanation());
        return consentService.sign(NURSE, issued.consentId(), signRequest(issued.consentId(), "SELF", null, true));
    }

    private TemplateResponse publishedTemplate(String code, String body) {
        TemplateResponse draft = templateService.create(ADMIN, request(code, body));
        return templateService.publish(ADMIN, draft.templateId());
    }

    private static TemplateRequest request(String code, String body) {
        return new TemplateRequest(code, "시험 양식", body,
                List.of(new SectionDef("diagnosis", "진단명")),
                List.of(new CheckDef("c1", "충분한 설명을 들었습니다", true), new CheckDef("c2", "사본 안내", false)));
    }

    private static ExplanationRequest explanation() {
        return new ExplanationRequest(Map.of("diagnosis", "급성 충수염"), List.of(staff()));
    }

    private static StaffEntry staff() {
        return new StaffEntry("김의사", "집도의", true);
    }

    private SignRequest signRequest(Long consentId, String type, String relation, boolean answer) {
        Map<String, Boolean> checks = new LinkedHashMap<>();
        checks.put("c1", answer);
        return new SignRequest(type, "홍길동", relation, checks, Base64.getEncoder().encodeToString(pngBytes()),
                shown(consentId));
    }

    private String shown(Long consentId) {
        return consentService.get(DOCTOR, consentId, null).contentSha256();
    }

    private static byte[] pngBytes() {
        try {
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(120, 40,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private ConsentStatus statusOf(Long consentId) {
        ConsentInstanceEntity consent = instanceRepository.findById(consentId).orElseThrow();
        return consent.getStatus();
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
