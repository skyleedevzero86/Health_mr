package com.sleekydz86.app.flow;

import com.sleekydz86.care.signeddocument.dto.MedicalDocumentItem;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentSearch;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentState;
import com.sleekydz86.care.signeddocument.service.MedicalDocumentSearchService;
import com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import com.sleekydz86.care.opinion.dto.MedicalOpinionRequest;
import com.sleekydz86.care.opinion.entity.DiagnosisKind;
import com.sleekydz86.care.opinion.service.MedicalOpinionService;
import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.entity.SignatureMethod;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentRequest;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentResponse;
import com.sleekydz86.care.signeddocument.dto.SignedPreviewResponse;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentStatus;
import com.sleekydz86.care.signeddocument.service.SignedDocumentCancelService;
import com.sleekydz86.care.signeddocument.service.SignedDocumentService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.domain.user.service.ProfessionalLicenseService;
import com.sleekydz86.domain.user.type.LicenseStatus;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sleekydz86.emrclinical.treatment.dto.TreatmentUpdateRequest;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CyclicBarrier;
import java.util.ArrayList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class SignedDocumentMySqlTest extends ConsistencyMySqlTestSupport {

    private static final Logger log = LoggerFactory.getLogger(SignedDocumentMySqlTest.class);

    private static final String PASSWORD = "Sign!2345";
    private static final SignedDocumentKind KIND = SignedDocumentKind.PRESCRIPTION;

    @Autowired
    private SignedDocumentService documentService;
    @Autowired
    private SignedDocumentCancelService cancelService;
    @Autowired
    private StaffSignatureService signatureService;
    @Autowired
    private PrescriptionService prescriptionService;
    @Autowired
    private MedicalOpinionService opinionService;
    @Autowired
    private ProfessionalLicenseService licenseService;
    @Autowired
    private MedicalDocumentSearchService searchService;
    @Autowired
    private DiagnosisCertificateService certificateService;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private final Map<String, byte[]> stored = new ConcurrentHashMap<>();

    @BeforeEach
    void prepare() {
        jdbc.update("UPDATE `user` SET password = ?, role = 'DOCTOR', account_status = 'ACTIVE', name = '정해인'",
                passwordEncoder.encode(PASSWORD));
        license(doctor(), "12345");
        jdbc.update("UPDATE institution SET institution_name = CONCAT('한빛병원', institution_code)");
        stored.clear();
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(1)))
                .when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> {
            byte[] content = stored.get(call.<String>getArgument(0));
            if (content == null) {
                throw new BusinessException("문서 파일을 읽지 못했습니다.");
            }
            return content;
        });
        doAnswer(call -> stored.remove(call.<String>getArgument(0))).when(documentObjectStorage).delete(anyString());
        signatureService.register(doctor(), signature(20));
    }

    @Test
    @DisplayName("미리보기에는 미서명 표시가 있고 서명하면 발급 당시 정보와 파일 세 개가 남는다")
    void issuesWithSnapshot() {
        // given
        Long prescriptionId = prescribed();
        SignedPreviewResponse preview = documentService.preview(doctor(), KIND, prescriptionId);

        // when
        SignedDocumentResponse issued = documentService.issue(doctor(), request(prescriptionId, preview));

        // then
        assertThat(preview.problems()).isEmpty();
        assertThat(preview.pages()).hasSize(1);
        assertThat(issued.versionNo()).isEqualTo(1);
        assertThat(issued.status()).isEqualTo(SignedDocumentStatus.ISSUED);
        assertThat(issued.signerName()).isEqualTo("정해인");
        assertThat(issued.licenseNumber()).isEqualTo("12345");
        assertThat(issued.institutionName()).isEqualTo("한빛병원" + HOME);
        assertThat(issued.files()).extracting(SignedDocumentResponse.File::format)
                .containsExactly(DocumentFormat.PDF, DocumentFormat.DOCX, DocumentFormat.HWP);
        assertThat(issued.files()).extracting(SignedDocumentResponse.File::original).containsExactly(true, false, false);
        byte[] pdf = documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF).content();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(pdf).isEqualTo(stored.get(key(issued.signedId(), "PDF")));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = DocumentFormat.class, names = "PDF", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("환자에게 드리는 문서는 PDF 로만 주고 보관한 다른 형식 파일은 지우지 않으며 거절한 요청은 출력 기록에 남지 않는다")
    void givesOnlyPdf(DocumentFormat format) {
        // given
        SignedDocumentResponse issued = issue(prescribed());
        Map<String, byte[]> before = Map.copyOf(stored);

        // when
        assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), format))
                .isInstanceOf(ValidationException.class).hasMessage("환자에게 드리는 문서는 PDF 로만 받을 수 있습니다.");

        // then
        assertThat(stored).containsExactlyInAnyOrderEntriesOf(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_PRINT'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("이름과 면허번호와 병원 이름과 서명이 바뀌고 퇴직해도 다시 받은 파일은 처음 그대로다")
    void reprintIsUnchanged() {
        // given
        Long nurse = member("nurse-kept", "NURSE");
        SignedDocumentResponse issued = issue(prescribed());
        byte[] first = documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF).content();

        // when
        signatureService.register(doctor(), signature(60));
        jdbc.update("UPDATE `user` SET name = '윤서하', account_status = 'RETIRED' WHERE id = ?", doctor());
        jdbc.update("UPDATE medical_license SET license_number = '99999'");
        jdbc.update("UPDATE institution SET institution_name = '새봄병원' WHERE institution_code = ?", HOME);

        // then
        assertThat(documentService.file(nurse, issued.signedId(), DocumentFormat.PDF).content()).isEqualTo(first);
        SignedDocumentResponse kept = documentService.list(nurse, KIND, issued.sourceId()).get(0);
        assertThat(kept.signerName()).isEqualTo("정해인");
        assertThat(kept.licenseNumber()).isEqualTo("12345");
        assertThat(kept.institutionName()).isEqualTo("한빛병원" + HOME);
    }

    @Test
    @DisplayName("담당이 아닌 의사와 관리자와 다른 병원은 서명할 수 없고 파일도 남지 않는다")
    void onlyAttendingDoctorSigns() {
        // given
        Long owner = doctor();
        Long prescriptionId = prescribed();
        SignedPreviewResponse preview = documentService.preview(owner, KIND, prescriptionId);
        Long colleague = member("colleague", "DOCTOR");
        signatureService.register(colleague, signature(60));
        int before = stored.size();

        // when then
        assertThatThrownBy(() -> documentService.preview(colleague, KIND, prescriptionId)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.issue(colleague, request(prescriptionId, preview))).isInstanceOf(ForbiddenException.class);
        TenantContext.setAdmin(true);
        assertThatThrownBy(() -> documentService.preview(owner, KIND, prescriptionId)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.issue(owner, request(prescriptionId, preview))).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        assertThatThrownBy(() -> documentService.preview(owner, KIND, prescriptionId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> documentService.issue(owner, request(prescriptionId, preview))).isInstanceOf(NotFoundException.class);
        assertThat(count()).isZero();
        assertThat(stored).hasSize(before);
    }

    @Test
    @DisplayName("다른 병원은 발급한 문서를 보거나 받거나 취소할 수 없고 원무는 처방전을 볼 수 없다")
    void readingFollowsHospitalAndRole() {
        // given
        Long owner = doctor();
        SignedDocumentResponse issued = issue(prescribed());
        Long desk = member("desk", "STAFF");

        // when then
        assertThatThrownBy(() -> documentService.list(desk, KIND, issued.sourceId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.pages(desk, issued.signedId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.file(desk, issued.signedId(), DocumentFormat.PDF)).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        Long foreigner = doctor();
        assertThat(documentService.list(foreigner, KIND, issued.sourceId())).isEmpty();
        assertThatThrownBy(() -> documentService.pages(foreigner, issued.signedId())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> documentService.file(foreigner, issued.signedId(), DocumentFormat.PDF)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> cancelService.cancel(foreigner, issued.signedId(), "잘못 발급")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> cancelService.cancel(owner, issued.signedId(), "잘못 발급")).isInstanceOf(NotFoundException.class);
        assertThat(status(issued.signedId())).isEqualTo("ISSUED");
    }

    @Test
    @DisplayName("면허번호나 서명이 없거나 확정하지 않은 처방과 취소된 진료의 처방은 발급되지 않는다")
    void missingConditionsBlockIssue() {
        // given
        Long pending = prescription(treatment(patient()));
        Long treatmentId = treatment(patient());
        Long ofCancelled = prescription(treatmentId);
        prescriptionService.prescribePrescription(ofCancelled);
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");
        Long prescriptionId = prescribed();

        // when then
        assertRefused(pending, "확정한 처방만");
        assertRefused(ofCancelled, "취소된 진료");
        jdbc.update("UPDATE medical_license SET license_status = 'SUSPENDED'");
        assertRefused(prescriptionId, "면허번호");
        jdbc.update("UPDATE medical_license SET license_status = 'VALID', verified_at = NULL");
        assertRefused(prescriptionId, "면허번호");
        jdbc.update("UPDATE medical_license SET verified_at = NOW(6)");
        jdbc.update("UPDATE professional_account SET link_status = 'REQUESTED'");
        assertRefused(prescriptionId, "면허번호");
        jdbc.update("UPDATE professional_account SET link_status = 'APPROVED'");
        signatureService.stop(doctor(), PASSWORD);
        SignedPreviewResponse preview = documentService.preview(doctor(), KIND, prescriptionId);
        assertThat(preview.signatureId()).isNull();
        assertThat(preview.problems()).anyMatch(problem -> problem.contains("서명이 없습니다"));
        assertThat(count()).isZero();
    }

    @Test
    @DisplayName("미리보기 뒤에 처방 내용이나 서명이 바뀌면 거절하고 올린 파일을 남기지 않는다")
    void changeAfterPreviewIsRefused() {
        // given
        Long prescriptionId = prescribed();
        SignedDocumentRequest old = request(prescriptionId, documentService.preview(doctor(), KIND, prescriptionId));
        jdbc.update("UPDATE prescription_item SET dose = '2정' WHERE prescription_id = ?", prescriptionId);

        // when
        Throwable changedContent = catchThrowable(() -> documentService.issue(doctor(), old));
        SignedDocumentRequest again = request(prescriptionId, documentService.preview(doctor(), KIND, prescriptionId));
        signatureService.register(doctor(), signature(60));
        int before = stored.size();
        Throwable changedSignature = catchThrowable(() -> documentService.issue(doctor(), again));

        // then
        assertThat(changedContent).isInstanceOf(DuplicateException.class).hasMessageContaining("내용이 바뀌었습니다");
        assertThat(changedSignature).isInstanceOf(DuplicateException.class).hasMessageContaining("서명이 바뀌었습니다");
        assertThat(stored).hasSize(before);
        assertThat(count()).isZero();
    }

    @Test
    @DisplayName("같은 내용은 두 번 발급되지 않고 내용이 바뀌면 예전 판을 남기고 새 판이 된다")
    void newVersionKeepsOld() {
        // given
        Long prescriptionId = prescribed();
        SignedDocumentResponse first = issue(prescriptionId);
        byte[] firstPdf = stored.get(key(first.signedId(), "PDF"));

        // when
        Throwable same = catchThrowable(() -> issue(prescriptionId));
        jdbc.update("UPDATE prescription_item SET dose = '2정' WHERE prescription_id = ?", prescriptionId);
        SignedDocumentResponse second = issue(prescriptionId);

        // then
        assertThat(same).isInstanceOf(DuplicateException.class).hasMessageContaining("이미 발급");
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(documentService.list(doctor(), KIND, prescriptionId)).extracting(SignedDocumentResponse::status)
                .containsExactly(SignedDocumentStatus.ISSUED, SignedDocumentStatus.SUPERSEDED);
        assertThat(stored.get(key(first.signedId(), "PDF"))).isEqualTo(firstPdf);
        assertThat(documentService.pages(doctor(), first.signedId())).hasSize(1);
        assertThatThrownBy(() -> documentService.file(doctor(), first.signedId(), DocumentFormat.PDF))
                .isInstanceOf(BusinessException.class).hasMessageContaining("조회만");
    }

    @Test
    @DisplayName("동시에 두 번 발급해도 하나만 남고 진 쪽이 올린 파일은 지워진다")
    void concurrentIssueLeavesOne() throws Exception {
        // given
        Long doctor = doctor();
        Long prescriptionId = prescribed();
        SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));

        // when
        Throwable second = whileOpen(() -> documentService.issue(doctor, request), () -> documentService.issue(doctor, request));

        // then
        assertThat(second).isInstanceOf(DuplicateException.class);
        assertThat(count()).isEqualTo(1);
        assertThat(documentKeys()).hasSize(3);
    }

    @Test
    @DisplayName("취소하면 사유와 처리자와 시각이 남고 조회만 되며 다시 취소할 수 없다")
    void cancelledIsReadOnly() {
        // given
        SignedDocumentResponse issued = issue(prescribed());

        // when
        cancelService.cancel(doctor(), issued.signedId(), "환자 정보 확인");

        // then
        SignedDocumentResponse cancelled = documentService.list(doctor(), KIND, issued.sourceId()).get(0);
        assertThat(cancelled.status()).isEqualTo(SignedDocumentStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("환자 정보 확인");
        assertThat(cancelled.endedByName()).isEqualTo("정해인");
        assertThat(cancelled.endedAt()).isNotNull();
        assertThat(documentService.pages(doctor(), issued.signedId())).hasSize(1);
        assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cancelService.cancel(doctor(), issued.signedId(), "다시")).isInstanceOf(BusinessException.class);
        assertThat(issue(issued.sourceId()).versionNo()).isEqualTo(2);
    }

    @Test
    @DisplayName("처방을 취소하면 발급한 처방전도 같은 사유로 함께 취소된다")
    void prescriptionCancelEndsDocument() {
        // given
        SignedDocumentResponse issued = issue(prescribed());

        // when
        prescriptionService.cancelPrescription(doctor(), issued.sourceId(), "약 변경 ".repeat(60));

        // then
        SignedDocumentResponse cancelled = documentService.list(doctor(), KIND, issued.sourceId()).get(0);
        assertThat(cancelled.status()).isEqualTo(SignedDocumentStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).startsWith("약 변경").hasSize(200);
        assertThat(cancelled.endedByName()).isEqualTo("정해인");
    }

    @Test
    @DisplayName("진료를 취소하면 발급한 처방전과 소견서도 함께 취소되고 처방 상태는 그대로다")
    void treatmentCancelEndsDocuments() {
        // given
        Long treatmentId = treatment(patient());
        Long prescriptionId = prescription(treatmentId);
        prescriptionService.prescribePrescription(prescriptionId);
        SignedDocumentResponse paper = issue(prescriptionId);
        SignedDocumentResponse opinion = issueOpinion(opinionService.write(doctor(), treatmentId, opinion("경과 양호", null)).opinionId());

        // when
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");

        // then
        for (SignedDocumentResponse issued : List.of(paper, opinion)) {
            SignedDocumentResponse ended = documentService.list(doctor(), issued.kind(), issued.sourceId()).get(0);
            assertThat(ended.status()).isEqualTo(SignedDocumentStatus.CANCELLED);
            assertThat(ended.cancelReason()).isEqualTo("환자 요청");
            assertThat(ended.endedByName()).isEqualTo("정해인");
            assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
        }
        assertThat(jdbc.queryForObject("SELECT prescription_status FROM prescription WHERE prescription_id = ?", String.class, prescriptionId))
                .isEqualTo("PRESCRIBED");
    }

    @Test
    @DisplayName("소견서를 고쳐 다시 서명하면 새 판이 되고 예전 판의 파일은 그대로다")
    void changedOpinionBecomesNewVersion() {
        // given
        Long opinionId = opinionService.write(doctor(), treatment(patient()), opinion("경과 양호", null)).opinionId();
        SignedDocumentResponse first = issueOpinion(opinionId);
        byte[] kept = stored.get(key(first.signedId(), "PDF"));
        SignedPreviewResponse old = documentService.preview(doctor(), SignedDocumentKind.OPINION, opinionId);

        // when
        opinionService.change(doctor(), opinionId, opinion("2주 뒤 재진 필요", 1));
        SignedDocumentResponse second = issueOpinion(opinionId);

        // then
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(stored.get(key(first.signedId(), "PDF"))).isEqualTo(kept);
        assertThat(status(first.signedId())).isEqualTo("SUPERSEDED");
        assertThatThrownBy(() -> documentService.issue(doctor(),
                new SignedDocumentRequest(SignedDocumentKind.OPINION, opinionId, old.contentSha256(), old.signatureId())))
                .isInstanceOf(DuplicateException.class).hasMessageContaining("내용이 바뀌었습니다");
        assertThatThrownBy(() -> opinionService.change(doctor(), opinionId, opinion("늦은 수정", 1))).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("소견서는 담당 의사만 쓰고 고치며 취소된 진료와 다른 병원과 관리자는 거절된다")
    void opinionRules() {
        // given
        Long owner = doctor();
        Long treatmentId = treatment(patient());
        Long opinionId = opinionService.write(owner, treatmentId, opinion("경과 양호", null)).opinionId();
        Long colleague = member("colleague-opinion", "DOCTOR");
        Long desk = member("desk-opinion", "STAFF");
        Long pharmacist = member("pharm-opinion", "PHARMACIST");
        issueOpinion(opinionId);

        // when then
        assertThatThrownBy(() -> opinionService.write(colleague, treatmentId, opinion("대신 작성", null))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> opinionService.change(colleague, opinionId, opinion("대신 수정", 1))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.preview(colleague, SignedDocumentKind.OPINION, opinionId)).isInstanceOf(ForbiddenException.class);
        assertThat(documentService.list(desk, SignedDocumentKind.OPINION, opinionId)).hasSize(1);
        assertThatThrownBy(() -> documentService.list(pharmacist, SignedDocumentKind.OPINION, opinionId)).isInstanceOf(ForbiddenException.class);
        TenantContext.setAdmin(true);
        assertThatThrownBy(() -> opinionService.write(owner, treatmentId, opinion("관리자", null))).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        Long foreigner = doctor();
        assertThatThrownBy(() -> opinionService.list(foreigner, treatmentId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> opinionService.write(foreigner, treatmentId, opinion("다른 병원", null))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> opinionService.change(foreigner, opinionId, opinion("다른 병원", 1))).isInstanceOf(NotFoundException.class);
        enter(HOME);
        treatmentService.cancelTreatment(owner, treatmentId, "환자 요청");
        assertThatThrownBy(() -> opinionService.change(owner, opinionId, opinion("취소 뒤 수정", 1))).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("소견서를 고치는 중에 들어온 서명은 기다렸다가 거절된다")
    void issueWaitsForOpenOpinionChange() throws Exception {
        // given
        Long doctor = doctor();
        Long opinionId = opinionService.write(doctor, treatment(patient()), opinion("경과 양호", null)).opinionId();
        SignedPreviewResponse preview = documentService.preview(doctor, SignedDocumentKind.OPINION, opinionId);

        // when
        Throwable refused = whileOpen(() -> opinionService.change(doctor, opinionId, opinion("2주 뒤 재진 필요", 1)),
                () -> documentService.issue(doctor, new SignedDocumentRequest(SignedDocumentKind.OPINION, opinionId,
                        preview.contentSha256(), preview.signatureId())));

        // then
        assertThat(refused).isInstanceOf(DuplicateException.class).hasMessageContaining("내용이 바뀌었습니다");
        assertThat(count()).isZero();
        assertThat(documentKeys()).isEmpty();
    }

    @Test
    @DisplayName("처방 취소가 저장되는 중에 들어온 서명은 기다렸다가 거절된다")
    void issueWaitsForOpenPrescriptionCancel() throws Exception {
        // given
        Long doctor = doctor();
        Long prescriptionId = prescribed();
        SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));

        // when
        Throwable refused = whileOpen(() -> prescriptionService.cancelPrescription(doctor, prescriptionId, "약 변경"),
                () -> documentService.issue(doctor, request));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class).hasMessageContaining("확정한 처방만");
        assertThat(count()).isZero();
        assertThat(documentKeys()).isEmpty();
    }

    @Test
    @DisplayName("서명이 저장되는 중에 들어온 처방 취소는 기다렸다가 발급한 문서까지 취소한다")
    void prescriptionCancelWaitsForOpenIssue() throws Exception {
        // given
        Long doctor = doctor();
        Long prescriptionId = prescribed();
        SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));

        // when
        Throwable cancelled = whileOpen(() -> documentService.issue(doctor, request),
                () -> prescriptionService.cancelPrescription(doctor, prescriptionId, "약 변경"));

        // then
        assertThat(cancelled).isNull();
        assertThat(jdbc.queryForList("SELECT status FROM signed_document", String.class)).containsExactly("CANCELLED");
    }

    @Test
    @DisplayName("서명하는 도중에 정지되거나 의사 역할이 바뀌거나 소속이 빠지면 발급되지 않는다")
    void stoppedWhileSigningIsRefused() throws Exception {
        // given
        Long doctor = doctor();
        Long prescriptionId = prescribed();
        SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));
        List<String> changes = List.of("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?",
                "UPDATE `user` SET role = 'NURSE' WHERE id = ?", "DELETE FROM user_institution WHERE user_id = ?");

        for (String change : changes) {
            // when
            Throwable refused = whileOpen(() -> jdbc.update(change, doctor), () -> documentService.issue(doctor, request));

            // then
            assertThat(refused).as(change).isInstanceOfAny(ForbiddenException.class, NotFoundException.class, BusinessException.class);
            assertThat(count()).as(change).isZero();
            assertThat(documentKeys()).as(change).isEmpty();
            jdbc.update("UPDATE `user` SET account_status = 'ACTIVE', role = 'DOCTOR' WHERE id = ?", doctor);
        }
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, true FROM institution WHERE institution_code = ?", doctor, HOME);
    }

    @Test
    @DisplayName("파일을 저장하지 못하면 기록이 없고 이미 올린 파일도 지우며 다시 하면 발급된다")
    void storageFailureLeavesNothing() {
        // given
        Long prescriptionId = prescribed();
        doAnswer(call -> {
            if (call.<String>getArgument(0).endsWith("hwp")) {
                throw new BusinessException("문서 파일을 저장하지 못했습니다.");
            }
            return stored.put(call.getArgument(0), call.getArgument(1));
        }).when(documentObjectStorage).put(anyString(), any(), anyString());

        // when
        Throwable failed = catchThrowable(() -> issue(prescriptionId));

        // then
        assertThat(failed).isInstanceOf(BusinessException.class);
        assertThat(count()).isZero();
        assertThat(documentKeys()).isEmpty();
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(1)))
                .when(documentObjectStorage).put(anyString(), any(), anyString());
        assertThat(issue(prescriptionId).versionNo()).isEqualTo(1);
    }

    @Test
    @DisplayName("파일은 올렸으나 기록을 저장하지 못하면 올린 파일을 지우고 실패를 감사 기록에 남긴다")
    void databaseFailureRemovesFiles() {
        // given
        Long prescriptionId = prescribed();
        SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor(), KIND, prescriptionId));
        jdbc.execute("ALTER TABLE signed_document_file RENAME COLUMN size_bytes TO size_kept");
        Throwable failed;

        // when
        try {
            failed = catchThrowable(() -> documentService.issue(doctor(), request));
        } finally {
            jdbc.execute("ALTER TABLE signed_document_file RENAME COLUMN size_kept TO size_bytes");
        }

        // then
        assertThat(failed).isNotNull();
        assertThat(count()).isZero();
        assertThat(documentKeys()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_SIGN_FAILED' AND entity_id = ?",
                Integer.class, "PRESCRIPTION:" + prescriptionId)).isEqualTo(1);
        assertThat(documentService.issue(doctor(), request).versionNo()).isEqualTo(1);
    }

    @Test
    @DisplayName("정리하지 못한 파일이 있어도 처음 실패를 알리고 기록은 남지 않는다")
    void cleanupFailureKeepsFirstError() {
        // given
        Long prescriptionId = prescribed();
        doAnswer(call -> {
            String key = call.getArgument(0);
            return key.endsWith("pdf") ? new byte[]{1} : stored.get(key);
        }).when(documentObjectStorage).get(anyString());
        doThrow(new BusinessException("문서 파일을 지우지 못했습니다.")).when(documentObjectStorage).delete(anyString());

        // when
        Throwable failed = catchThrowable(() -> issue(prescriptionId));

        // then
        assertThat(failed).isInstanceOf(BusinessException.class).hasMessageContaining("만든 것과 달라");
        assertThat(count()).isZero();
    }

    @Test
    @DisplayName("보관한 파일이 없거나 달라졌으면 보거나 받을 수 없다")
    void missingOrChangedFileIsRefused() {
        // given
        SignedDocumentResponse issued = issue(prescribed());
        String key = key(issued.signedId(), "PDF");
        byte[] kept = stored.get(key);

        // when then
        stored.put(key, new byte[]{1, 2, 3});
        assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF))
                .isInstanceOf(BusinessException.class).hasMessageContaining("발급한 것과 다릅니다");
        assertThatThrownBy(() -> documentService.pages(doctor(), issued.signedId())).isInstanceOf(BusinessException.class);
        stored.remove(key);
        assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
        stored.put(key, kept);
        assertThat(documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF).content()).isEqualTo(kept);
    }

    @Test
    @DisplayName("감사 기록에 환자 이름과 파일 위치와 서명 그림이 남지 않는다")
    void auditHasNoPersonalData() {
        // given
        SignedDocumentResponse issued = issue(prescribed());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'READ' AND entity_id = ?", Integer.class,
                "PRESCRIPTION:" + issued.sourceId())).as("미리보기도 조회 기록을 남긴다").isEqualTo(1);

        // when
        documentService.pages(doctor(), issued.signedId());
        documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF);
        cancelService.cancel(doctor(), issued.signedId(), "남도현 환자 요청");

        // then
        List<String> rows = jdbc.queryForList("SELECT CONCAT_WS('|', action_type, before_data, after_data) FROM audit_log "
                + "WHERE entity_type = 'SIGNED_DOCUMENT' AND entity_id = ? ORDER BY id", String.class, String.valueOf(issued.signedId()));
        assertThat(rows).satisfiesExactly(
                row -> assertThat(row).startsWith("DOCUMENT_SIGN").contains("version=1"),
                row -> assertThat(row).startsWith("READ"),
                row -> assertThat(row).startsWith("DOCUMENT_PRINT").contains("format=PDF"),
                row -> assertThat(row).startsWith("DOCUMENT_CANCEL"));
        assertThat(rows).allSatisfy(row -> assertThat(row).doesNotContain("남도현", "signed-documents/", "iVBOR", "아세트아미노펜정"));
    }

    @Test
    @DisplayName("데이터베이스가 유효한 문서를 두 개 허용하지 않고 기존 데이터베이스용 SQL 은 두 번 실행해도 된다")
    void databaseGuardsAndUpgradeIsRepeatable() throws Exception {
        // given
        issue(prescribed());

        // when
        for (int i = 0; i < 2; i++) {
            for (String section : List.of("add_user_license_number", "create_signed_document_tables", "create_medical_opinion_table",
                    "create_medical_professional_tables")) {
                try (Connection connection = MYSQL.adminConnection()) {
                    ScriptUtils.executeSqlScript(connection,
                            new EncodedResource(new FileSystemResource(MigrationSql.upgrade(section)), StandardCharsets.UTF_8));
                }
            }
        }

        // then
        assertThat(count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND index_name = 'uk_signed_document_active' AND non_unique = 0", Integer.class)).isEqualTo(1);
    }

    private void assertRefused(Long prescriptionId, String reason) {
        SignedPreviewResponse preview = documentService.preview(doctor(), KIND, prescriptionId);
        assertThat(preview.problems()).anyMatch(problem -> problem.contains(reason));
        assertThatThrownBy(() -> documentService.issue(doctor(), request(prescriptionId, preview)))
                .isInstanceOf(BusinessException.class).hasMessageContaining(reason);
    }

    private SignedDocumentResponse issue(Long prescriptionId) {
        return documentService.issue(doctor(), request(prescriptionId, documentService.preview(doctor(), KIND, prescriptionId)));
    }

    private static void save(List<byte[]> pages, String name) {
        String folder = System.getenv("HM_PAPER_OUT");
        for (int i = 0; folder != null && i < pages.size(); i++) {
            try {
                java.nio.file.Files.write(java.nio.file.Path.of(folder, name + "-" + (i + 1) + ".png"), pages.get(i));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    @Test
    @DisplayName("소견서의 기간이 거꾸로거나 시작하는 날이 없으면 입력 확인에서 걸린다")
    void opinionPeriodMustBeInOrder() {
        // given
        LocalDate early = LocalDate.of(2026, 12, 1);
        LocalDate late = LocalDate.of(2026, 12, 30);

        // when then
        assertThat(visit(early, late).isPeriodInOrder()).isTrue();
        assertThat(visit(early, null).isPeriodInOrder()).isTrue();
        assertThat(visit(late, early).isPeriodInOrder()).isFalse();
        assertThat(visit(null, late).isPeriodInOrder()).isFalse();
    }

    @Test
    @DisplayName("처방전과 의사소견서는 정한 양식대로 한 쪽에 나오고 소견이 길면 다음 쪽으로 이어진다")
    void formsFitOnePage() {
        // given
        Long treatmentId = treatment(patient());
        Long opinionId = opinionService.write(doctor(), treatmentId, opinion("경과가 양호합니다", null)).opinionId();
        Long longId = opinionService.write(doctor(), treatmentId, opinion("경과가 양호합니다\n".repeat(150), null)).opinionId();

        // when
        List<byte[]> prescription = documentService.pages(doctor(), issue(prescribed()).signedId());
        List<byte[]> opinion = documentService.pages(doctor(), issueOpinion(opinionId).signedId());
        List<byte[]> longOpinion = documentService.pages(doctor(), issueOpinion(longId).signedId());

        // then
        assertThat(prescription).hasSize(1);
        assertThat(opinion).hasSize(1);
        assertThat(longOpinion).hasSizeGreaterThan(1);
        save(prescription, "form-prescription");
        save(opinion, "form-opinion");
        save(longOpinion, "form-opinion-long");
        save(documentService.preview(doctor(), KIND, prescribed()).pages(), "form-unsigned");
    }

    @Test
    @DisplayName("진단서도 담당 의사가 서명해 발급하고 진단서를 폐기하면 발급한 문서가 함께 취소된다")
    void certificateIsSignedAndRevoked() {
        // given
        Long colleague = member("colleague-certificate", "DOCTOR");
        Long certificateId = certificate(patient());
        SignedPreviewResponse preview = documentService.preview(doctor(), SignedDocumentKind.CERTIFICATE, certificateId);

        // when
        SignedDocumentResponse issued = documentService.issue(doctor(), new SignedDocumentRequest(SignedDocumentKind.CERTIFICATE,
                certificateId, preview.contentSha256(), preview.signatureId()));
        save(documentService.pages(doctor(), issued.signedId()), "form-certificate");
        Throwable other = catchThrowable(() -> documentService.preview(colleague, SignedDocumentKind.CERTIFICATE, certificateId));
        certificateService.revoke(doctor(), certificateId, "병명을 잘못 적음");

        // then
        assertThat(preview.problems()).isEmpty();
        assertThat(preview.pages()).hasSize(1);
        assertThat(other).isInstanceOf(ForbiddenException.class);
        assertThat(status(issued.signedId())).isEqualTo("CANCELLED");
        assertThat(documentService.preview(doctor(), SignedDocumentKind.CERTIFICATE, certificateId).problems())
                .anyMatch(problem -> problem.contains("폐기한 진단서"));
        assertThatThrownBy(() -> documentService.file(doctor(), issued.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("담당 의사가 바뀌면 예전 담당 의사는 소견서를 발급할 수 없고 새 담당 의사가 새로 써서 발급한다")
    void changedTreatmentDoctorStopsOldOpinion() {
        // given
        Long successor = member("successor-opinion", "DOCTOR");
        Long treatmentId = treatment(patient());
        Long opinionId = opinionService.write(doctor(), treatmentId, opinion("경과 양호", null)).opinionId();
        SignedPreviewResponse before = documentService.preview(doctor(), SignedDocumentKind.OPINION, opinionId);

        // when
        jdbc.update("UPDATE treatments SET treatment_doc = ? WHERE treatment_id = ?", successor, treatmentId);
        Throwable refused = catchThrowable(() -> documentService.issue(doctor(), new SignedDocumentRequest(SignedDocumentKind.OPINION,
                opinionId, before.contentSha256(), before.signatureId())));

        // then
        assertThat(before.problems()).isEmpty();
        assertThat(refused).isInstanceOf(BusinessException.class).hasMessageContaining("담당 의사가 바뀐");
        assertThat(count()).isZero();
        assertThat(documentKeys()).isEmpty();
    }

    @Test
    @DisplayName("진료 취소와 서명이 겹치면 먼저 저장한 쪽이 끝난 뒤 처리되어 유효한 문서가 남지 않는다")
    void treatmentCancelAndIssueWaitForEachOther() throws Exception {
        // given
        Long doctor = doctor();
        Long first = prescribed();
        Long second = prescribed();
        SignedDocumentRequest firstRequest = request(first, documentService.preview(doctor, KIND, first));
        SignedDocumentRequest secondRequest = request(second, documentService.preview(doctor, KIND, second));

        // when
        Throwable refused = whileOpen(() -> treatmentService.cancelTreatment(doctor, treatmentOf(first), "환자 요청"),
                () -> documentService.issue(doctor, firstRequest));
        Throwable cancelled = whileOpen(() -> documentService.issue(doctor, secondRequest),
                () -> treatmentService.cancelTreatment(doctor, treatmentOf(second), "환자 요청"));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(cancelled).isNull();
        assertThat(jdbc.queryForList("SELECT status FROM signed_document", String.class)).containsExactly("CANCELLED");
    }

    @Test
    @DisplayName("진단서 폐기와 서명이 겹치면 먼저 저장한 쪽이 끝난 뒤 처리되어 유효한 문서가 남지 않는다")
    void certificateRevokeAndIssueWaitForEachOther() throws Exception {
        // given
        Long doctor = doctor();
        Long first = certificate(patient());
        Long second = certificate(patient());
        SignedPreviewResponse firstPreview = documentService.preview(doctor, SignedDocumentKind.CERTIFICATE, first);
        SignedPreviewResponse secondPreview = documentService.preview(doctor, SignedDocumentKind.CERTIFICATE, second);

        // when
        Throwable refused = whileOpen(() -> certificateService.revoke(doctor, first, "병명을 잘못 적음"),
                () -> documentService.issue(doctor, new SignedDocumentRequest(SignedDocumentKind.CERTIFICATE, first,
                        firstPreview.contentSha256(), firstPreview.signatureId())));
        Throwable cancelled = whileOpen(() -> documentService.issue(doctor, new SignedDocumentRequest(SignedDocumentKind.CERTIFICATE, second,
                        secondPreview.contentSha256(), secondPreview.signatureId())),
                () -> certificateService.revoke(doctor, second, "병명을 잘못 적음"));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(cancelled).isNull();
        assertThat(jdbc.queryForList("SELECT status FROM signed_document", String.class)).containsExactly("CANCELLED");
    }

    @RepeatedTest(5)
    @DisplayName("담당 의사를 바꾸는 중에 그 의사가 처방전이나 소견서를 발급해도 서로 막지 않고 차례로 끝난다")
    void doctorChangeAndIssueDoNotDeadlock() throws Exception {
        // given
        Long doctor = doctor();
        Long colleague = member("colleague-change", "DOCTOR");
        Long prescriptionId = prescribed();
        Long treatmentId = treatmentOf(prescriptionId);
        Long opinionId = opinionService.write(doctor, treatmentId, opinion("경과 양호", null)).opinionId();
        SignedDocumentRequest paper = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));
        SignedPreviewResponse preview = documentService.preview(doctor, SignedDocumentKind.OPINION, opinionId);
        SignedDocumentRequest opinion = new SignedDocumentRequest(SignedDocumentKind.OPINION, opinionId,
                preview.contentSha256(), preview.signatureId());

        // when
        jdbc.update("UPDATE treatments SET treatment_doc = ? WHERE treatment_id = ?", colleague, treatmentId);
        Throwable paperIssued = whileOpen(() -> assignAtCommit(treatmentId, doctor), () -> documentService.issue(doctor, paper));
        Throwable opinionRefused = whileOpen(() -> assignAtCommit(treatmentId, colleague), () -> documentService.issue(doctor, opinion));

        // then
        assertThat(paperIssued).isNull();
        assertThat(opinionRefused).isInstanceOf(BusinessException.class).hasMessageContaining("담당 의사가 바뀐");
        assertThat(jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, treatmentId))
                .isEqualTo(colleague);
        assertThat(jdbc.queryForList("SELECT document_kind FROM signed_document", String.class)).containsExactly("PRESCRIPTION");
    }

    @RepeatedTest(5)
    @DisplayName("담당 의사를 바꾸는 중에 그 의사가 소견서를 써도 서로 막지 않고 차례로 끝난다")
    void doctorChangeAndWriteDoNotDeadlock() throws Exception {
        // given
        Long doctor = doctor();
        Long treatmentId = treatment(patient());
        jdbc.update("UPDATE treatments SET treatment_doc = ? WHERE treatment_id = ?", member("colleague-write", "DOCTOR"), treatmentId);

        // when
        Throwable written = whileOpen(() -> assignAtCommit(treatmentId, doctor),
                () -> opinionService.write(doctor, treatmentId, opinion("경과 양호", null)));

        // then
        assertThat(written).isNull();
        assertThat(jdbc.queryForObject("SELECT doctor_id FROM medical_opinion", Long.class)).isEqualTo(doctor);
    }

    @Test
    @DisplayName("담당 의사 변경과 처방전 발급을 스무 번 동시에 해도 교착이 없고 기다린 시간과 실패 건수를 남긴다")
    void doctorChangeAndIssueTogether() throws Exception {
        // given
        Long doctor = doctor();
        Long colleague = member("colleague-together", "DOCTOR");
        List<Throwable> failures = new ArrayList<>();
        long longest = 0;

        // when
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                Long prescriptionId = prescribed();
                Long treatmentId = treatmentOf(prescriptionId);
                SignedDocumentRequest request = request(prescriptionId, documentService.preview(doctor, KIND, prescriptionId));
                jdbc.update("UPDATE treatments SET treatment_doc = ? WHERE treatment_id = ?", colleague, treatmentId);
                TreatmentUpdateRequest change = new TreatmentUpdateRequest();
                change.setDoctorId(doctor);
                change.setRevisionNo(0);
                change.setHandoverReason("오후 수술");
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<Long>> works = List.of(
                        pool.submit(() -> timed(together, failures, () -> treatmentService.updateTreatment(colleague, treatmentId, change))),
                        pool.submit(() -> timed(together, failures, () -> documentService.issue(doctor, request))));
                for (Future<Long> work : works) {
                    longest = Math.max(longest, work.get(60, TimeUnit.SECONDS));
                }
            }
        } finally {
            pool.shutdownNow();
        }

        // then
        log.info("동시 실행 20번 실패 {}건 가장 오래 걸린 시간 {}밀리초", failures.size(), longest);
        assertThat(failures).isEmpty();
        assertThat(count()).isEqualTo(20);
    }

    private static long timed(CyclicBarrier together, List<Throwable> failures, Runnable work) throws Exception {
        together.await(20, TimeUnit.SECONDS);
        long started = System.nanoTime();
        Throwable failure = catchThrowable(() -> inHome(work));
        if (failure != null) {
            synchronized (failures) {
                failures.add(failure);
            }
        }
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    @Test
    @DisplayName("두 병원에 소속된 의사는 면허번호 하나로 두 병원에서 각각 문서를 발급한다")
    void sharedDoctorIssuesInBothHospitals() {
        // given
        Long shared = doctor();
        SignedDocumentResponse home = issueOpinion(opinionService.write(shared, treatment(patient()), opinion("경과 양호", null)).opinionId());
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", shared, OTHER);
        enter(OTHER);
        Long treatmentId = treatment(patient());
        jdbc.update("UPDATE treatments SET treatment_doc = ? WHERE treatment_id = ?", shared, treatmentId);
        signatureService.register(shared, signature(40));
        Long opinionId = opinionService.write(shared, treatmentId, opinion("2주 뒤 재진", null)).opinionId();
        SignedPreviewResponse preview = documentService.preview(shared, SignedDocumentKind.OPINION, opinionId);

        // when
        SignedDocumentResponse other = documentService.issue(shared, new SignedDocumentRequest(SignedDocumentKind.OPINION, opinionId,
                preview.contentSha256(), preview.signatureId()));

        // then
        assertThat(List.of(home.licenseNumber(), other.licenseNumber())).containsOnly("12345");
        assertThat(other.institutionName()).isEqualTo("한빛병원" + OTHER);
        assertThat(home.institutionName()).isEqualTo("한빛병원" + HOME);
    }

    @Test
    @DisplayName("같은 면허를 쓰는 다른 계정에서 자격정지로 바꿔도 발급과 겹치지 않고 자격정지 중에 온 발급은 거절된다")
    void licenseStopAndIssueWaitForEachOther() throws Exception {
        // given
        Long doctor = doctor();
        Long admin = member("chief-license", "ADMIN");
        Long another = member("doctor-another", "DOCTOR");
        jdbc.update("INSERT INTO professional_account (intt_cd, professional_id, user_id, link_status, active_user, requested_at, "
                + "self_confirmed_at, decided_by, decided_at) SELECT intt_cd, professional_id, ?, 'APPROVED', ?, NOW(6), NOW(6), ?, NOW(6) "
                + "FROM professional_account WHERE active_user = ?", another, another, admin, doctor);
        Long linkId = jdbc.queryForObject("SELECT link_id FROM professional_account WHERE active_user = ?", Long.class, another);
        Long firstId = prescribed();
        Long secondId = prescribed();
        SignedDocumentRequest first = request(firstId, documentService.preview(doctor, KIND, firstId));
        SignedDocumentRequest second = request(secondId, documentService.preview(doctor, KIND, secondId));
        Runnable stop = () -> {
            TenantContext.setAdmin(true);
            licenseService.changeStatus(admin, linkId, LicenseStatus.SUSPENDED);
        };

        // when
        Throwable stopped = whileOpen(() -> documentService.issue(doctor, first), stop);
        boolean stopWaited = secondWaited;
        String issued = jdbc.queryForObject("SELECT status FROM signed_document", String.class);
        TenantContext.setAdmin(true);
        licenseService.changeStatus(admin, linkId, LicenseStatus.VALID);
        enter(HOME);
        Throwable refused = whileOpen(stop, () -> documentService.issue(doctor, second));

        // then
        assertThat(stopped).isNull();
        assertThat(stopWaited).isTrue();
        assertThat(issued).isEqualTo("ISSUED");
        assertThat(refused).isInstanceOf(BusinessException.class).hasMessageContaining("면허번호");
        assertThat(count()).isEqualTo(1);
        assertThat(documentKeys()).hasSize(3);
    }

    private void assignAtCommit(Long treatmentId, Long doctorId) {
        treatmentService.lockStatus(treatmentId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
                TreatmentUpdateRequest change = new TreatmentUpdateRequest();
                change.setDoctorId(doctorId);
                change.setRevisionNo(jdbc.queryForObject("SELECT revision_no FROM treatments WHERE treatment_id = ?", Integer.class, treatmentId));
                change.setHandoverReason("오후 수술");
                Long current = jdbc.queryForObject("SELECT treatment_doc FROM treatments WHERE treatment_id = ?", Long.class, treatmentId);
                treatmentService.updateTreatment(current, treatmentId, change);
            }
        });
    }

    private Long treatmentOf(Long prescriptionId) {
        return jdbc.queryForObject("SELECT treatment_id FROM prescription WHERE prescription_id = ?", Long.class, prescriptionId);
    }

    @Test
    @DisplayName("문서 목록은 환자와 의사와 발급 기간과 서명과 발급 상태로 찾고 확정하지 않은 처방은 나오지 않는다")
    void searchesDocuments() {
        // given
        prescription(treatment(patient()));
        Long unsigned = prescribed();
        Long signed = prescribed();
        Long cancelled = prescribed();
        SignedDocumentResponse kept = issue(signed);
        jdbc.update("UPDATE prescription_item SET dose = '2정' WHERE prescription_id = ?", signed);
        SignedDocumentResponse latest = issue(signed);
        cancelService.cancel(doctor(), issue(cancelled).signedId(), "잘못 발급");
        Long patientNo = jdbc.queryForObject("SELECT patient_no FROM prescription WHERE prescription_id = ?", Long.class, signed);
        LocalDate today = LocalDate.now();

        // when then
        assertThat(found(find(null, null, null, null, null, null, null))).containsExactly(cancelled, signed, unsigned);
        assertThat(found(find(patientNo, null, null, null, null, null, null))).containsExactly(signed);
        assertThat(found(find(null, "도현", "해인", null, null, null, null))).hasSize(3);
        assertThat(found(find(null, "%", null, null, null, null, null))).isEmpty();
        assertThat(found(find(null, null, "없는의사", null, null, null, null))).isEmpty();
        assertThat(found(find(null, null, null, today, today, null, null))).containsExactly(cancelled, signed);
        assertThat(found(find(null, null, null, today.plusDays(1), null, null, null))).isEmpty();
        assertThat(found(find(null, null, null, null, null, false, null))).containsExactly(unsigned);
        assertThat(found(find(null, null, null, null, null, true, null))).containsExactly(cancelled, signed);
        assertThat(found(find(null, null, null, null, null, null, MedicalDocumentState.NOT_ISSUED))).containsExactly(unsigned);
        assertThat(found(find(null, null, null, null, null, null, MedicalDocumentState.CANCELLED))).containsExactly(cancelled);
        MedicalDocumentItem row = searchService.sources(doctor(), KIND, find(null, null, null, null, null, null, MedicalDocumentState.ISSUED),
                PageRequest.of(0, 20)).getContent().get(0);
        assertThat(row.signedId()).isEqualTo(latest.signedId());
        assertThat(row.versionNo()).isEqualTo(2);
        Page<MedicalDocumentItem> history = searchService.issued(doctor(), null, find(patientNo, null, null, null, null, null, null), PageRequest.of(0, 1));
        assertThat(history.getTotalElements()).isEqualTo(2);
        assertThat(searchService.issued(doctor(), KIND, find(null, null, null, null, null, null, MedicalDocumentState.SUPERSEDED),
                PageRequest.of(0, 20)).getContent()).extracting(MedicalDocumentItem::signedId).containsExactly(kept.signedId());
        assertThatThrownBy(() -> searchService.sources(doctor(), KIND, find(null, null, null, today, today.minusDays(1), null, null),
                PageRequest.of(0, 20))).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("문서 목록과 발급 이력은 다른 병원 것을 주지 않고 역할이 볼 수 없는 종류를 빼며 조회 기록에 환자 이름을 남기지 않는다")
    void searchFollowsHospitalAndRole() {
        // given
        Long pharmacist = member("pharmacist-list", "PHARMACIST");
        Long desk = member("desk-list", "STAFF");
        Long records = member("records-list", "MEDICAL_RECORDS");
        MedicalDocumentSearch all = find(null, null, null, null, null, null, null);
        MedicalDocumentSearch named = find(null, "남도현", null, null, null, null, null);
        PageRequest first = PageRequest.of(0, 20);
        issue(prescribed());
        Long opinionId = opinionService.write(doctor(), treatment(patient()), opinion("경과 양호", null)).opinionId();
        issueOpinion(opinionId);
        Long certificateId = certificate(patient());

        Long patientNo = jdbc.queryForObject("SELECT patient_no FROM medical_opinion WHERE opinion_id = ?", Long.class, opinionId);

        // when then
        assertThat(searchService.issued(doctor(), null, all, first).getTotalElements()).isEqualTo(2);
        assertThat(searchService.sources(doctor(), SignedDocumentKind.OPINION, find(patientNo, null, null, null, null, null, null), first)
                .getTotalElements()).isEqualTo(1);
        assertThat(searchService.issued(pharmacist, null, all, first).getContent())
                .extracting(MedicalDocumentItem::kind).containsExactly(SignedDocumentKind.PRESCRIPTION);
        assertThat(searchService.issued(desk, null, all, first).getContent())
                .extracting(MedicalDocumentItem::kind).containsExactly(SignedDocumentKind.OPINION);
        assertThat(searchService.sources(desk, SignedDocumentKind.OPINION, named, first).getContent())
                .extracting(MedicalDocumentItem::sourceId).containsExactly(opinionId);
        assertThat(searchService.sources(desk, SignedDocumentKind.CERTIFICATE, all, first).getContent())
                .extracting(MedicalDocumentItem::sourceId).contains(certificateId);
        assertThatThrownBy(() -> searchService.sources(desk, KIND, all, first)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> searchService.sources(pharmacist, SignedDocumentKind.OPINION, all, first)).isInstanceOf(ForbiddenException.class);
        assertThat(searchService.issued(records, null, all, first).getContent()).isEmpty();
        for (SignedDocumentKind kind : SignedDocumentKind.values()) {
            if (kind != SignedDocumentKind.EXAM_RESULT) {
                assertThatThrownBy(() -> searchService.issued(records, kind, all, first)).as(kind.name()).isInstanceOf(ForbiddenException.class);
                assertThatThrownBy(() -> searchService.sources(records, kind, all, first)).as(kind.name()).isInstanceOf(ForbiddenException.class);
            }
        }
        assertThatThrownBy(() -> searchService.sources(doctor(), SignedDocumentKind.FEE_DETAIL, all, first)).isInstanceOf(ForbiddenException.class);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', entity_id, before_data, after_data, reason) FROM audit_log WHERE entity_type = 'SIGNED_DOCUMENT'",
                String.class)).anyMatch(row -> row.startsWith("list:OPINION")).anyMatch(row -> row.endsWith("patient:" + patientNo)).noneMatch(row -> row.contains("남도현"));
        enter(OTHER);
        for (SignedDocumentKind kind : SignedDocumentKind.values()) {
            if (kind != SignedDocumentKind.FEE_DETAIL) {
                assertThat(searchService.sources(doctor(), kind, all, first).getContent()).isEmpty();
            }
        }
        assertThat(searchService.issued(doctor(), null, all, first).getContent()).isEmpty();
    }

    private List<Long> found(MedicalDocumentSearch search) {
        return searchService.sources(doctor(), KIND, search, PageRequest.of(0, 20)).getContent().stream()
                .map(MedicalDocumentItem::sourceId).toList();
    }

    private static MedicalDocumentSearch find(Long patientNo, String patientName, String doctorName, LocalDate from, LocalDate to,
                                              Boolean signed, MedicalDocumentState state) {
        return new MedicalDocumentSearch(patientNo, patientName, doctorName, null, null, from, to, signed, state);
    }

    private Long certificate(Long patientNo) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM kcd_code WHERE code = 'J02'", Integer.class) == 0) {
            jdbc.update("INSERT INTO kcd_code (active, code, name_korean) VALUES (b'1', 'J02', '급성 인두염')");
        }
        DiagnosisCertificateCreateRequest request = new DiagnosisCertificateCreateRequest();
        request.setPatientId(patientNo);
        request.setDoctorId(doctor());
        request.setKcdCode("J02");
        request.setDiagnosisName("급성 인두염");
        request.setDiagnosisDate(LocalDate.of(2026, 12, 30));
        request.setClinicalFindings("일주일 동안 쉬어야 합니다");
        request.setPurpose("회사 제출");
        return certificateService.issue(doctor(), request).getCertificateId();
    }

    private static MedicalOpinionRequest visit(LocalDate from, LocalDate to) {
        return new MedicalOpinionRequest("급성 인두염", DiagnosisKind.CLINICAL, "경과 양호", null, null, null, from, to,
                null, null, null, null, null, null);
    }

    private SignedDocumentResponse issueOpinion(Long opinionId) {
        SignedPreviewResponse preview = documentService.preview(doctor(), SignedDocumentKind.OPINION, opinionId);
        assertThat(preview.problems()).isEmpty();
        return documentService.issue(doctor(), new SignedDocumentRequest(SignedDocumentKind.OPINION, opinionId,
                preview.contentSha256(), preview.signatureId()));
    }

    private static MedicalOpinionRequest opinion(String content, Integer revisionNo) {
        return new MedicalOpinionRequest("급성 인두염", DiagnosisKind.FINAL, content, null, null, null,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 30), null, null, null, "강남의료원", "물을 자주 드세요", revisionNo);
    }

    private static SignedDocumentRequest request(Long prescriptionId, SignedPreviewResponse preview) {
        return new SignedDocumentRequest(KIND, prescriptionId, preview.contentSha256(), preview.signatureId());
    }

    private Long prescribed() {
        Long prescriptionId = prescription(treatment(patient()));
        prescriptionService.prescribePrescription(prescriptionId);
        return prescriptionId;
    }

    private Long prescription(Long treatmentId) {
        PrescriptionItemCreateRequest item = new PrescriptionItemCreateRequest();
        item.setDrugCode("642100100");
        item.setDrugName("아세트아미노펜정");
        item.setDosage("식후 30분");
        item.setDose("1정");
        item.setFrequency(3);
        item.setDays(3);
        item.setTotalQuantity(9);
        item.setUnit("정");
        PrescriptionCreateRequest request = new PrescriptionCreateRequest();
        request.setTreatmentId(treatmentId);
        request.setPatientNo(jdbc.queryForObject("SELECT patient_no FROM treatments WHERE treatment_id = ?", Long.class, treatmentId));
        request.setPrescriptionDocId(doctor());
        request.setPrescriptionType(PrescriptionType.OUTPATIENT);
        request.setPrescriptionItems(List.of(item));
        return prescriptionService.registerPrescription(request).getPrescriptionId();
    }

    private Long member(String loginId, String role) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                + "SELECT ?, '한지우', ?, ?, 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'",
                loginId, passwordEncoder.encode(PASSWORD), role, HOME);
        Long id = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, true FROM institution WHERE institution_code = ?", id, HOME);
        return id;
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM signed_document", Integer.class);
    }

    private String status(Long signedId) {
        return jdbc.queryForObject("SELECT status FROM signed_document WHERE signed_id = ?", String.class, signedId);
    }

    private String key(Long signedId, String format) {
        return jdbc.queryForObject("SELECT object_key FROM signed_document_file WHERE signed_id = ? AND file_format = ?",
                String.class, signedId, format);
    }

    private List<String> documentKeys() {
        return stored.keySet().stream().filter(key -> key.startsWith("signed-documents/")).toList();
    }

    private static SignatureRegisterRequest signature(int top) {
        BufferedImage image = new BufferedImage(300, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pen = image.createGraphics();
        pen.setColor(Color.BLACK);
        pen.fillRect(30, top, 200, 6);
        pen.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return new SignatureRegisterRequest(SignatureMethod.DRAW, Base64.getEncoder().encodeToString(out.toByteArray()), PASSWORD);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
