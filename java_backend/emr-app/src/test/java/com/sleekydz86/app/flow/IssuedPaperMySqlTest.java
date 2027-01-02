package com.sleekydz86.app.flow;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.entity.SignatureMethod;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentItem;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentSearch;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentRequest;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentResponse;
import com.sleekydz86.care.signeddocument.dto.SignedPreviewResponse;
import com.sleekydz86.care.signeddocument.entity.SignMethod;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.service.MedicalDocumentSearchService;
import com.sleekydz86.care.signeddocument.service.SignedDocumentCancelService;
import com.sleekydz86.care.signeddocument.service.SignedDocumentService;
import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationRequest;
import com.sleekydz86.care.visitconfirmation.service.VisitConfirmationService;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.payment.dto.PaymentCancelRequest;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultUpdateRequest;
import com.sleekydz86.support.examination.journal.service.ExaminationResultService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.Set;
import java.util.ArrayList;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class IssuedPaperMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PASSWORD = "Sign!2345";

    @Autowired
    private SignedDocumentService documentService;
    @Autowired
    private SignedDocumentCancelService cancelService;
    @Autowired
    private StaffSignatureService signatureService;
    @Autowired
    private MedicalDocumentSearchService searchService;
    @Autowired
    private VisitConfirmationService confirmationService;
    @Autowired
    private ExaminationResultService resultService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private MedicalFeeService medicalFeeService;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private final Map<String, byte[]> stored = new ConcurrentHashMap<>();

    @BeforeEach
    void prepare() {
        jdbc.update("UPDATE `user` SET password = ?", passwordEncoder.encode(PASSWORD));
        license(doctor(), "12345");
        stored.clear();
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(1)))
                .when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> stored.get(call.<String>getArgument(0)));
        doAnswer(call -> stored.remove(call.<String>getArgument(0))).when(documentObjectStorage).delete(anyString());
        signatureService.register(doctor(), signature(20));
    }

    @Test
    @DisplayName("진료확인서는 그 기간에 마친 진료만 담고 서명과 발급자를 함께 남긴다")
    void visitConfirmationHoldsCompletedVisitsOnly() throws Exception {
        // given
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        visit(patientNo, "2026-12-10 10:00:00", "COMPLETED");
        visit(patientNo, "2026-12-12 10:00:00", "CANCELLED");
        visit(patientNo, "2026-11-30 10:00:00", "COMPLETED");
        Long id = confirmation(patientNo, null);

        // when
        SignedDocumentResponse issued = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, id);

        // then
        String text = text(issued);
        assertThat(text).contains("2026년 12월 01일", "2026년 12월 10일", "2회", "보험 청구")
                .doesNotContain("2026년 12월 12일", "2026년 11월 30일");
        assertThat(issued.signMethod()).isEqualTo(SignMethod.IMAGE);
        assertThat(issued.signerId()).isEqualTo(doctor());
        assertThat(issued.issuedBy()).isEqualTo(doctor());
        assertThat(issued.issuerName()).isEqualTo("정해인");
    }

    @Test
    @DisplayName("진료확인서는 마친 진료가 없거나 남이 고치거나 수정 번호가 다르거나 다른 병원이면 거절된다")
    void visitConfirmationRefusals() {
        // given
        Long patientNo = patient();
        Long treatmentId = visit(patientNo, "2026-12-01 10:00:00", "IN_PROGRESS");
        assertThatThrownBy(() -> confirmation(patientNo, null)).isInstanceOf(BusinessException.class).hasMessageContaining("마친 기록이 없습니다");
        jdbc.update("UPDATE treatments SET treatment_status = 'COMPLETED' WHERE treatment_id = ?", treatmentId);
        Long id = confirmation(patientNo, null);
        Long colleague = member("colleague", "DOCTOR");
        Long owner = doctor();
        SignedDocumentRequest ready = ready(owner, SignedDocumentKind.VISIT_CONFIRMATION, id);

        // when
        confirmationService.change(owner, id, period("재직 증빙", 1));

        // then
        assertThatThrownBy(() -> confirmationService.change(owner, id, period("다른 용도", 1))).isInstanceOf(DuplicateException.class);
        assertThatThrownBy(() -> confirmationService.change(colleague, id, period("다른 용도", 2))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> documentService.issue(owner, ready)).isInstanceOf(DuplicateException.class);
        assertThatThrownBy(() -> documentService.preview(colleague, SignedDocumentKind.VISIT_CONFIRMATION, id)).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        assertThatThrownBy(() -> confirmationService.get(doctor(), id)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> confirmationService.change(doctor(), id, period("다른 용도", 2))).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("세부산정내역서는 원무가 서명 없이 발급하고 항목별 부담금은 미제공으로 적는다")
    void feeDetailIsIssuedByDesk() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid("COVERED");

        // when
        SignedPreviewResponse preview = documentService.preview(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        SignedDocumentResponse issued = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);

        // then
        assertThat(preview.signatureId()).isNull();
        assertThat(issued.signMethod()).isEqualTo(SignMethod.NONE);
        assertThat(issued.signerId()).isNull();
        assertThat(issued.signerName()).isNull();
        assertThat(issued.licenseNumber()).isNull();
        assertThat(issued.issuedBy()).isEqualTo(desk);
        assertThat(issued.issuerName()).isEqualTo("한지우");
        assertThat(text(issued)).contains("진찰료", "10,000원", "20,000원", "급여", "미제공", "6,000원", "14,000원", "발급자 한지우");
        SignedPreviewResponse again = documentService.preview(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThatThrownBy(() -> documentService.issue(desk, new SignedDocumentRequest(SignedDocumentKind.FEE_DETAIL, paymentId,
                again.contentSha256(), null))).isInstanceOf(DuplicateException.class).hasMessageContaining("이미 발급");
    }

    @Test
    @DisplayName("세부산정내역서는 의사와 간호사가 다루지 못하고 원무는 서명 문서를 발급하거나 취소하지 못한다")
    void feeDetailRoles() {
        // given
        Long desk = member("desk", "STAFF");
        Long nurse = member("nurse", "NURSE");
        Long paymentId = paid(null);
        SignedDocumentResponse issued = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        Long confirmationId = confirmation(patientNo, null);
        SignedDocumentResponse signed = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, confirmationId);

        // when then
        for (Long other : List.of(doctor(), nurse)) {
            assertThatThrownBy(() -> documentService.preview(other, SignedDocumentKind.FEE_DETAIL, paymentId)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> documentService.pages(other, issued.signedId())).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> cancelService.cancel(other, issued.signedId(), "잘못 발급")).isInstanceOf(ForbiddenException.class);
        }
        assertThatThrownBy(() -> documentService.preview(desk, SignedDocumentKind.VISIT_CONFIRMATION, confirmationId)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> cancelService.cancel(desk, signed.signedId(), "잘못 발급")).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        assertThatThrownBy(() -> documentService.pages(desk, issued.signedId())).isInstanceOf(BaseException.class);
        enter(HOME);
        cancelService.cancel(desk, issued.signedId(), "잘못 발급");
        assertThat(status(issued.signedId())).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("항목 합계가 저장된 총액과 다르거나 금액이 없거나 취소된 수납은 발급되지 않는다")
    void feeDetailRefusesUnsureAmounts() {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);

        // when then
        jdbc.update("UPDATE payment SET payment_total_amount = 30000 WHERE payment_id = ?", paymentId);
        assertProblem(desk, paymentId, "항목 합계");
        jdbc.update("UPDATE payment SET payment_total_amount = 20000, payment_self_pay = NULL WHERE payment_id = ?", paymentId);
        assertProblem(desk, paymentId, "금액이 정해지지 않은");
        jdbc.update("UPDATE payment SET payment_self_pay = 6000, payment_status = 'CANCELLED' WHERE payment_id = ?", paymentId);
        assertProblem(desk, paymentId, "취소된 수납");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document", Integer.class)).isZero();
    }

    @Test
    @DisplayName("환불하면 발급한 내역서가 취소되고 다시 발급하면 청구 금액은 그대로이고 환불 금액이 따로 적힌다")
    void refundCancelsFeeDetail() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        SignedDocumentResponse first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);

        // when
        actAs(desk, () -> paymentService.refundPayment(paymentId, new PaymentRefundRequest(2000L, PaymentMethod.CASH), "refund-key-0001"));

        // then
        assertThat(status(first.signedId())).isEqualTo("CANCELLED");
        SignedDocumentResponse second = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(text(second)).contains("20,000원", "2,000원", "6,000원");
    }

    @Test
    @DisplayName("수납을 취소하거나 진료를 취소하면 발급한 세부산정내역서도 함께 취소되고 다시 발급되지 않는다")
    void cancelledSourceCancelsFeeDetail() {
        // given
        Long desk = member("desk", "STAFF");
        Long first = unpaid();
        Long second = unpaid();
        Long paymentCancelled = issue(desk, SignedDocumentKind.FEE_DETAIL, first).signedId();
        Long treatmentCancelled = issue(desk, SignedDocumentKind.FEE_DETAIL, second).signedId();
        Long treatmentId = jdbc.queryForObject("SELECT treatment_id FROM payment WHERE payment_id = ?", Long.class, second);

        // when
        actAs(desk, () -> paymentService.cancelPayment(first, new PaymentCancelRequest("잘못 등록")));
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");

        // then
        assertThat(status(paymentCancelled)).isEqualTo("CANCELLED");
        assertThat(status(treatmentCancelled)).isEqualTo("CANCELLED");
        assertProblem(desk, first, "취소된 수납");
        assertProblem(desk, second, "취소된 진료");
    }

    @Test
    @DisplayName("세부산정내역서를 발급하는 중에 들어온 진료 취소는 기다렸다가 그 문서까지 취소한다")
    void treatmentCancelWaitsForFeeDetail() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long doctor = doctor();
        Long paymentId = unpaid();
        Long treatmentId = jdbc.queryForObject("SELECT treatment_id FROM payment WHERE payment_id = ?", Long.class, paymentId);
        SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);

        // when
        Throwable refused = whileOpen(() -> documentService.issue(desk, ready), () -> treatmentService.cancelTreatment(doctor, treatmentId, "환자 요청"));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(jdbc.queryForList("SELECT status FROM signed_document", String.class)).containsExactly("CANCELLED");
    }

    @Test
    @DisplayName("원무로 바뀐 예전 담당 의사와 관리자는 서명 문서를 미리 보거나 발급할 수 없다")
    void formerDoctorCannotPreview() {
        // given
        Long owner = doctor();
        Long treatmentId = treatment(patient());
        resultService.confirm(owner, result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16"));
        SignedDocumentRequest ready = ready(owner, SignedDocumentKind.EXAM_RESULT, treatmentId);
        int before = stored.size();
        Long paymentId = paid(null);

        // when then
        for (String role : List.of("STAFF", "NURSE", "MEDICAL_RECORDS")) {
            jdbc.update("UPDATE `user` SET role = ? WHERE id = ?", role, owner);
            assertThatThrownBy(() -> documentService.preview(owner, SignedDocumentKind.EXAM_RESULT, treatmentId)).as(role).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> documentService.issue(owner, ready)).as(role).isInstanceOf(ForbiddenException.class);
        }
        jdbc.update("UPDATE `user` SET role = 'ADMIN' WHERE id = ?", owner);
        TenantContext.setAdmin(true);
        assertThatThrownBy(() -> documentService.preview(owner, SignedDocumentKind.EXAM_RESULT, treatmentId)).isInstanceOf(ForbiddenException.class);
        assertThat(stored).hasSize(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_SIGN_FAILED'", Integer.class)).isZero();
        assertThat(issue(owner, SignedDocumentKind.FEE_DETAIL, paymentId).issuedBy()).isEqualTo(owner);
    }

    @Test
    @DisplayName("감면이 있으면 감면 금액이 함께 나오고 저장된 금액끼리 맞지 않으면 발급되지 않는다")
    void discountIsShown() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        jdbc.update("UPDATE payment SET payment_self_pay = 5400, payment_current_money = 5400, contract_discount_rate = 10 WHERE payment_id = ?", paymentId);

        // when
        String text = text(issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId));

        // then
        assertThat(text).contains("감면 금액", "600원", "5,400원", "14,000원", "20,000원");
        Long broken = paid(null);
        jdbc.update("UPDATE payment SET payment_insurance_money = 13000, contract_discount_rate = 0 WHERE payment_id = ?", broken);
        assertProblem(desk, broken, "부담금 합계");
    }

    @Test
    @DisplayName("미리보기 뒤에 마친 진료가 늘면 진료확인서 발급을 거절하고 취소한 뒤 다시 발급하면 이력에 둘 다 남는다")
    void visitAddedAfterPreview() {
        // given
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        Long id = confirmation(patientNo, null);
        SignedDocumentRequest ready = ready(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, id);
        visit(patientNo, "2026-12-05 10:00:00", "COMPLETED");

        // when
        Throwable refused = catchThrowable(() -> documentService.issue(doctor(), ready));
        SignedDocumentResponse first = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, id);
        cancelService.cancel(doctor(), first.signedId(), "용도 변경");
        SignedDocumentResponse second = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, id);

        // then
        assertThat(refused).isInstanceOf(DuplicateException.class);
        List<SignedDocumentResponse> history = documentService.list(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, id);
        assertThat(history).extracting(SignedDocumentResponse::versionNo).containsExactly(2, 1);
        assertThat(history).extracting(SignedDocumentResponse::cancelReason).containsExactly(null, "용도 변경");
        assertThat(history.get(1).endedByName()).isEqualTo("정해인");
        assertThatThrownBy(() -> documentService.file(doctor(), first.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
        assertThat(documentService.file(doctor(), second.signedId(), DocumentFormat.PDF).content()).isNotEmpty();
    }

    @Test
    @DisplayName("진료비를 고치면 발급한 세부산정내역서는 변경 전 문서가 되어 받을 수 없고 PDF 와 앞선 기록은 그대로이며 새 판이 앞 판과 이어진다")
    void feeChangeEndsIssuedFeeDetail() {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        Long treatmentId = treatmentOf(paymentId);
        resultService.confirm(doctor(), result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16"));
        Long exam = issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId).signedId();
        SignedDocumentResponse first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        documentService.file(desk, first.signedId(), DocumentFormat.PDF);
        Map<String, byte[]> files = Map.copyOf(stored);
        List<Map<String, Object>> audits = jdbc.queryForList("SELECT * FROM audit_log ORDER BY 1");
        Map<String, Object> before = jdbc.queryForMap("SELECT content_sha256, version_no, issued_by, issuer_name, signed_at FROM signed_document WHERE signed_id = ?", first.signedId());

        // when
        actAs(desk, () -> medicalFeeService.updateMedicalFee(onlyFee(treatmentId), new MedicalFeeUpdateRequest(null, 3, null)));

        // then
        Map<String, Object> ended = jdbc.queryForMap("SELECT status, active_source, ended_by, ended_at, cancel_reason FROM signed_document WHERE signed_id = ?", first.signedId());
        assertThat(ended.get("status")).isEqualTo("SUPERSEDED");
        assertThat(ended.get("active_source")).isNull();
        assertThat(ended.get("ended_by")).isEqualTo(desk);
        assertThat(ended.get("ended_at")).isNotNull();
        assertThat(ended.get("cancel_reason").toString()).contains("진료비 수정", "AA154", "10,000원 2개", "10,000원 3개");
        assertThatThrownBy(() -> documentService.file(desk, first.signedId(), DocumentFormat.PDF)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> documentService.print(desk, List.of(first.signedId()))).isInstanceOf(BusinessException.class);
        assertThat(documentService.pages(desk, first.signedId())).isNotEmpty();
        assertThat(jdbc.queryForMap("SELECT content_sha256, version_no, issued_by, issuer_name, signed_at FROM signed_document WHERE signed_id = ?", first.signedId())).isEqualTo(before);
        assertThat(stored).containsAllEntriesOf(files);
        assertThat(jdbc.queryForList("SELECT * FROM audit_log ORDER BY 1")).containsAll(audits);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', user_id, after_data) FROM audit_log WHERE action_type = 'DOCUMENT_SUPERSEDE' AND entity_id = ?", String.class,
                String.valueOf(first.signedId()))).singleElement().asString().startsWith(desk + " \"status=SUPERSEDED version=1 ").contains("AA154");
        assertThat(status(exam)).isEqualTo("ISSUED");
        assertProblem(desk, paymentId, "합계");
        total(paymentId, 30_000, 9_000);
        SignedDocumentResponse second = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(second.previousSignedId()).isEqualTo(first.signedId());
        List<SignedDocumentResponse> history = documentService.list(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThat(history).extracting(SignedDocumentResponse::previousSignedId).containsExactly(first.signedId(), null);
        assertThat(history.get(1).endedByName()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT after_data FROM audit_log WHERE action_type = 'DOCUMENT_ISSUE' AND entity_id = ?", String.class,
                String.valueOf(second.signedId()))).contains("previous=" + first.signedId());
    }

    @Test
    @DisplayName("합계 금액이 같아도 산정 항목이 바뀌면 변경 전 문서가 되고 새 판에는 바뀐 항목이 나온다")
    void sameTotalDifferentItems() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        Long treatmentId = treatmentOf(paymentId);
        Long first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId).signedId();
        jdbc.update("INSERT INTO medical_type (intt_cd, is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (?, b'1', 'D2200', 10000, '일반혈액검사')", HOME);
        Long other = jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = 'D2200'", Long.class);

        // when
        actAs(desk, () -> medicalFeeService.updateMedicalFee(onlyFee(treatmentId), new MedicalFeeUpdateRequest(other, null, null)));

        // then
        assertThat(status(first)).isEqualTo("SUPERSEDED");
        String text = text(issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId));
        assertThat(text).contains("D2200", "20,000원").doesNotContain("AA154");
    }

    @Test
    @DisplayName("진료비를 더하거나 지워도 변경 전 문서가 되고 실제로 바뀐 것이 없으면 발급한 문서가 그대로 유효하다")
    void addAndRemoveAndNoChange() {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        Long treatmentId = treatmentOf(paymentId);
        Long feeId = onlyFee(treatmentId);
        Long first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId).signedId();
        jdbc.update("INSERT INTO medical_type (intt_cd, is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (?, b'1', 'D2200', 5000, '일반혈액검사')", HOME);
        Long added = jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = 'D2200'", Long.class);

        // when then
        actAs(desk, () -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, 2, 10_000L)));
        assertThat(status(first)).isEqualTo("ISSUED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_SUPERSEDE'", Integer.class)).isZero();
        actAs(desk, () -> medicalFeeService.createMedicalFee(new MedicalFeeRequest(added, 1), treatmentId));
        assertThat(reason(first)).contains("진료비 추가", "D2200", "5,000원 1개");
        total(paymentId, 25_000, 7_500);
        Long second = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId).signedId();
        allowFeeChanges();
        actAs(desk, () -> medicalFeeService.deleteMedicalFee(feeId, "잘못 등록함"));
        assertThat(reason(second)).contains("진료비 삭제", "AA154");
        assertThat(jdbc.queryForList("SELECT status FROM signed_document ORDER BY version_no", String.class)).containsExactly("SUPERSEDED", "SUPERSEDED");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"수정", "삭제", "추가"})
    @DisplayName("발급하는 중에 들어온 진료비 변경은 기다렸다가 그 문서를 변경 전 문서로 만든다")
    void feeChangeWaitsForIssue(String change) throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        Runnable work = feeChange(change, paymentId);

        // when
        Throwable refused = whileOpen(() -> documentService.issue(desk, ready), () -> actAs(desk, work));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(jdbc.queryForList("SELECT status FROM signed_document", String.class)).containsExactly("SUPERSEDED");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"수정", "삭제", "추가"})
    @DisplayName("진료비를 바꾸는 중에 들어온 발급은 기다렸다가 거절되어 옛 항목이 나가지 않는다")
    void issueWaitsForFeeChange(String change) throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        Runnable work = feeChange(change, paymentId);
        Set<String> files = Set.copyOf(stored.keySet());

        // when
        Throwable refused = whileOpen(() -> actAs(desk, work), () -> documentService.issue(desk, ready));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isInstanceOf(BaseException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document", Integer.class)).isZero();
        assertThat(stored.keySet()).isEqualTo(files);
    }

    @Test
    @DisplayName("진료비 변경과 발급과 진료 취소가 한꺼번에 스무 번 겹쳐도 교착이 없고 유효한 문서는 늘 지금 항목과 같다")
    void feeChangeAndIssueAndCancelTogether() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long doctor = doctor();
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Throwable> unexpected = new ArrayList<>();
        int issuedFirst = 0;

        // when
        try {
            for (int round = 0; round < 20; round++) {
                Long paymentId = unpaid();
                Long treatmentId = treatmentOf(paymentId);
                SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
                Runnable change = feeChange(List.of("수정", "삭제", "추가").get(round % 3), paymentId);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Throwable>> sent = new ArrayList<>();
                long later = round * 50L;
                List<Runnable> works = new ArrayList<>(List.of(() -> documentService.issue(desk, ready), () -> {
                    pause(later);
                    actAs(desk, change);
                }));
                if (round % 4 > 1) {
                    works.add(() -> {
                        pause(later);
                        treatmentService.cancelTreatment(doctor, treatmentId, "환자 요청");
                    });
                }
                for (Runnable each : works) {
                    sent.add(pool.submit(() -> {
                        start.await();
                        enter(HOME);
                        return catchThrowable(each::run);
                    }));
                }
                start.countDown();
                for (Future<Throwable> one : sent) {
                    Throwable error = one.get(60, TimeUnit.SECONDS);
                    if (error != null && !(error instanceof BaseException)) {
                        unexpected.add(error);
                    }
                }
                if (works.size() == 2) {
                    assertThat(sent.get(1).get()).as("진료비 변경 " + round).isNull();
                }
                issuedFirst += jdbc.queryForObject("SELECT COUNT(*) FROM signed_document WHERE source_id = ?", Integer.class, paymentId);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document WHERE source_id = ? AND status = 'ISSUED'", Integer.class, paymentId)).as("겹침 " + round).isZero();
            }
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(unexpected).isEmpty();
        assertThat(issuedFirst).isBetween(1, 19);
    }

    @Test
    @DisplayName("세부산정내역서 목록은 다른 병원 원무에게 비어 있고 감면 기록이 없으면 미제공이며 저장값이 거꾸로면 발급되지 않는다")
    void otherDeskAndUnknownDiscount() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long unknown = paid(null);
        jdbc.update("UPDATE payment SET payment_self_pay = 5400, payment_current_money = 5400, contract_discount_rate = NULL WHERE payment_id = ?", unknown);
        Long reversed = paid(null);
        jdbc.update("UPDATE payment SET payment_insurance_money = 15000 WHERE payment_id = ?", reversed);
        MedicalDocumentSearch all = new MedicalDocumentSearch(null, null, null, null, null, null, null, null, null);

        // when
        SignedDocumentResponse issued = issue(desk, SignedDocumentKind.FEE_DETAIL, unknown);

        // then
        assertThat(text(issued)).contains("감면 금액 미제공");
        assertProblem(desk, reversed, "부담금 합계");
        assertThat(searchService.sources(desk, SignedDocumentKind.FEE_DETAIL, all, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(2);
        enter(OTHER);
        Long otherDesk = doctor();
        jdbc.update("UPDATE `user` SET role = 'STAFF' WHERE id = ?", otherDesk);
        assertThat(searchService.sources(otherDesk, SignedDocumentKind.FEE_DETAIL, all, PageRequest.of(0, 20)).getContent()).isEmpty();
        assertThatThrownBy(() -> documentService.pages(otherDesk, issued.signedId())).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("돈을 더 받아도 발급한 내역서는 유효하고 발급 당시 수납액이 그대로 적혀 있으며 다시 발급하면 새 수납액이 적힌다")
    void additionalPaymentKeepsIssuedPaper() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid("COVERED");
        jdbc.update("UPDATE payment SET payment_status = 'PARTIAL', payment_current_money = 2000, payment_amount = 2000, payment_remain_money = 4000 WHERE payment_id = ?", paymentId);
        SignedDocumentResponse first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        String before = text(first);

        // when
        actAs(desk, () -> paymentService.updatePayment(paymentId, additional()));

        // then
        assertThat(jdbc.queryForObject("SELECT payment_current_money FROM payment WHERE payment_id = ?", Long.class, paymentId)).isEqualTo(3000L);
        assertThat(status(first.signedId())).isEqualTo("ISSUED");
        assertThat(before).contains("발급 당시 수납액 2,000원", "남은 금액 4,000원", "발급 일시 기준");
        assertThat(text(first)).isEqualTo(before);
        SignedDocumentResponse second = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThat(text(second)).contains("발급 당시 수납액 3,000원", "남은 금액 3,000원");
        assertThat(reason(first.signedId())).isEqualTo("SUPERSEDED 새 판 발급");
        assertThat(second.previousSignedId()).isEqualTo(first.signedId());
    }

    @Test
    @DisplayName("급여 구분이 없는 옛 일부 수납은 옛 금액으로 돈을 더 받지 않으며 이미 발급한 내역서는 그대로 유효하다")
    void oldPaymentWithoutCoverageKindIsNotCollected() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        jdbc.update("UPDATE payment SET payment_status = 'PARTIAL', payment_current_money = 2000, payment_amount = 2000, payment_remain_money = 4000 WHERE payment_id = ?", paymentId);
        SignedDocumentResponse first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        String before = text(first);

        // when
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(() -> actAs(desk, () -> paymentService.updatePayment(paymentId, additional())));

        // then
        assertThat(refused).isInstanceOf(com.sleekydz86.finance.payment.exception.PaymentAmountOutdatedException.class);
        assertThat(jdbc.queryForObject("SELECT payment_current_money FROM payment WHERE payment_id = ?", Long.class, paymentId)).isEqualTo(2000L);
        assertThat(status(first.signedId())).isEqualTo("ISSUED");
        assertThat(text(first)).isEqualTo(before);
    }

    @Test
    @DisplayName("진료비 변경이 되돌려지면 문서 상태와 까닭과 감사 기록도 함께 되돌려져 그대로 받을 수 있다")
    void rolledBackFeeChangeKeepsDocument() {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        Long feeId = onlyFee(treatmentOf(paymentId));
        Long signedId = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId).signedId();
        Map<String, Object> before = jdbc.queryForMap("SELECT * FROM signed_document WHERE signed_id = ?", signedId);
        List<String> seen = new ArrayList<>();

        // when
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            actAs(desk, () -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, 3, null)));
            seen.add(status(signedId));
            transaction.setRollbackOnly();
        });

        // then
        assertThat(seen).containsExactly("SUPERSEDED");
        assertThat(jdbc.queryForMap("SELECT * FROM signed_document WHERE signed_id = ?", signedId)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT quantity FROM medical_fee WHERE medical_fee_id = ?", Integer.class, feeId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_SUPERSEDE'", Integer.class)).isZero();
        assertThat(documentService.file(desk, signedId, DocumentFormat.PDF).content()).isNotEmpty();
    }

    @Test
    @DisplayName("변경 전 문서를 여섯 곳에서 한꺼번에 다시 발급해도 유효한 문서는 하나이고 남는 파일도 그 문서 것뿐이다")
    void reissueTogetherLeavesOneValid() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        ExecutorService pool = Executors.newFixedThreadPool(6);

        // when then
        try {
            for (int round = 0; round < 5; round++) {
                Long paymentId = paid(null);
                Long feeId = onlyFee(treatmentOf(paymentId));
                Long first = issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId).signedId();
                actAs(desk, () -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, 3, null)));
                total(paymentId, 30_000, 9_000);
                SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Throwable>> sent = new ArrayList<>();
                for (int each = 0; each < 6; each++) {
                    sent.add(pool.submit(() -> {
                        start.await();
                        enter(HOME);
                        return catchThrowable(() -> documentService.issue(desk, ready));
                    }));
                }
                start.countDown();
                List<Throwable> refused = new ArrayList<>();
                for (Future<Throwable> one : sent) {
                    Throwable error = one.get(60, TimeUnit.SECONDS);
                    if (error != null) {
                        refused.add(error);
                    }
                }
                assertThat(refused).hasSize(5).allMatch(BaseException.class::isInstance);
                assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', version_no, status) FROM signed_document WHERE source_id = ? ORDER BY version_no", String.class, paymentId))
                        .containsExactly("1 SUPERSEDED", "2 ISSUED");
                assertThat(status(first)).isEqualTo("SUPERSEDED");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document_file", Integer.class))
                        .isEqualTo((int) stored.keySet().stream().filter(key -> !key.startsWith("signatures/")).count());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("환불이 저장되는 중에 들어온 발급은 기다렸다가 거절되어 옛 금액이 나가지 않는다")
    void refundAndIssueDoNotCross() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid(null);
        SignedDocumentRequest ready = ready(desk, SignedDocumentKind.FEE_DETAIL, paymentId);

        // when
        Throwable refused = whileOpen(
                () -> actAs(desk, () -> paymentService.refundPayment(paymentId, new PaymentRefundRequest(2000L, PaymentMethod.CASH), "refund-key-0002")),
                () -> documentService.issue(desk, ready));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isInstanceOf(DuplicateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document WHERE status = 'ISSUED'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("검사결과지는 확정한 결과만 담고 확정할 때의 단위와 참고치를 그대로 쓴다")
    void examResultUsesConfirmedValues() throws Exception {
        // given
        Long treatmentId = treatment(patient());
        Long confirmed = result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16");
        Long waiting = result(treatmentId, "백혈구", "7200", null, null);
        assertThat(documentService.preview(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId).problems())
                .anyMatch(problem -> problem.contains("확정한 검사 결과가 없습니다"));

        // when
        resultService.confirm(doctor(), confirmed);
        jdbc.update("UPDATE examination SET reference_range = '1 - 2', result_unit = 'mg'");
        SignedDocumentResponse issued = issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId);

        // then
        assertThat(text(issued)).contains("혈색소", "13.5", "g/dL", "12 - 16").doesNotContain("백혈구", "1 - 2");
        assertThatThrownBy(() -> resultService.updateResult(confirmed, edited("14.0"))).isInstanceOf(BusinessException.class).hasMessageContaining("확정");
        assertThatThrownBy(() -> resultService.deleteResult(doctor(), confirmed, "잘못 입력")).isInstanceOf(BusinessException.class).hasMessageContaining("확정");
        resultService.updateResult(waiting, edited("7300"));
        assertThat(jdbc.queryForObject("SELECT examination_result FROM examination_result WHERE examination_result_id = ?", String.class, waiting)).isEqualTo("7300");
    }

    @Test
    @DisplayName("확정을 풀거나 진료를 취소하면 발급한 검사결과지도 취소되고 다른 병원과 간호사는 확정하지 못한다")
    void unconfirmCancelsExamResult() {
        // given
        Long nurse = member("nurse", "NURSE");
        Long treatmentId = treatment(patient());
        Long resultId = result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16");
        assertThatThrownBy(() -> resultService.confirm(nurse, resultId)).isInstanceOf(ForbiddenException.class);
        enter(OTHER);
        assertThatThrownBy(() -> resultService.confirm(doctor(), resultId)).isInstanceOf(NotFoundException.class);
        enter(HOME);
        resultService.confirm(doctor(), resultId);
        SignedDocumentResponse first = issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId);

        // when
        resultService.unconfirm(doctor(), resultId, "단위 확인");
        String afterUnconfirm = status(first.signedId());
        resultService.confirm(doctor(), resultId);
        SignedDocumentResponse second = issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId);
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");

        // then
        assertThat(afterUnconfirm).isEqualTo("CANCELLED");
        assertThat(status(second.signedId())).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> resultService.unconfirm(doctor(), resultId, "다시 확인")).isInstanceOf(BusinessException.class).hasMessageContaining("취소된 진료");
    }

    @Test
    @DisplayName("확정을 푸는 중에 들어온 검사결과지 발급은 기다렸다가 거절된다")
    void unconfirmAndIssueDoNotCross() throws Exception {
        // given
        Long doctor = doctor();
        Long treatmentId = treatment(patient());
        Long resultId = result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16");
        resultService.confirm(doctor, resultId);
        SignedDocumentRequest ready = ready(doctor, SignedDocumentKind.EXAM_RESULT, treatmentId);

        // when
        Throwable refused = whileOpen(() -> resultService.unconfirm(doctor, resultId, "단위 확인"), () -> documentService.issue(doctor, ready));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isInstanceOf(BaseException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signed_document", Integer.class)).isZero();
    }

    @Test
    @DisplayName("여러 문서는 고른 순서대로 한 파일이 되고 문서마다 출력 기록이 남으며 하나라도 안 되면 전체를 주지 않는다")
    void printsTogether() throws Exception {
        // given
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        SignedDocumentResponse visit = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, confirmation(patientNo, null));
        Long treatmentId = treatment(patient());
        Long resultId = result(treatmentId, "혈색소", "13.5", "g/dL", "12 - 16");
        resultService.confirm(doctor(), resultId);
        SignedDocumentResponse exam = issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId);

        // when
        byte[] merged = documentService.print(doctor(), List.of(exam.signedId(), visit.signedId()));

        // then
        try (PDDocument document = Loader.loadPDF(merged)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(document.getNumberOfPages()).isEqualTo(2);
            assertThat(text.indexOf("검 사 결 과 지")).isGreaterThanOrEqualTo(0).isLessThan(text.indexOf("진 료 확 인 서"));
        }
        assertThat(printed()).isEqualTo(2);
        Long pharmacist = member("pharmacist", "PHARMACIST");
        assertThatThrownBy(() -> documentService.print(pharmacist, List.of(visit.signedId()))).isInstanceOf(ForbiddenException.class);
        cancelService.cancel(doctor(), exam.signedId(), "잘못 발급");
        assertThatThrownBy(() -> documentService.print(doctor(), List.of(exam.signedId(), visit.signedId()))).isInstanceOf(BusinessException.class);
        assertThat(printed()).isEqualTo(2);
    }

    @Test
    @DisplayName("항목이 많고 이름이 길면 다음 쪽으로 이어지고 쪽마다 표 제목이 다시 나오며 빠지는 항목이 없다")
    void longPapersContinue() throws Exception {
        // given
        Long desk = member("desk", "STAFF");
        Long paymentId = paid("NON_COVERED");
        Long treatmentId = jdbc.queryForObject("SELECT treatment_id FROM payment WHERE payment_id = ?", Long.class, paymentId);
        String longName = "자기공명영상진단 뇌 조영제 주입 전후 촬영 및 판독 특수검사 추가 항목 ";
        for (int i = 1; i <= 40; i++) {
            jdbc.update("INSERT INTO medical_type (intt_cd, is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (?, b'1', ?, 1000, ?)",
                    HOME, "HE" + (100 + i), longName + (100 + i) + "번");
            jdbc.update("INSERT INTO medical_fee (intt_cd, medical_fee_amount, quantity, medical_type_id, treatment_id) SELECT ?, 1000, 1, MAX(medical_type_id), ? FROM medical_type",
                    HOME, treatmentId);
            result(treatmentId, longName + i, i == 1 ? "소견 문장이 길게 이어집니다. ".repeat(60) + "마지막 문장" : "결과 " + (100 + i), "mg/dL", "70 - 99");
        }
        jdbc.update("UPDATE payment SET payment_total_amount = 60000, payment_insurance_money = 54000 WHERE payment_id = ?", paymentId);
        for (Long id : jdbc.queryForList("SELECT examination_result_id FROM examination_result", Long.class)) {
            resultService.confirm(doctor(), id);
        }

        // when
        String fee = text(issue(desk, SignedDocumentKind.FEE_DETAIL, paymentId));
        String exam = text(issue(doctor(), SignedDocumentKind.EXAM_RESULT, treatmentId));

        // then
        for (int i = 1; i <= 40; i++) {
            assertThat(fee).contains("HE" + (100 + i));
            assertThat(i == 1 ? exam.replaceAll("\\s", "") : exam).contains(i == 1 ? "마지막문장" : "결과 " + (100 + i));
        }
        assertThat(fee.split("급여 구분", -1).length).isGreaterThan(3);
        assertThat(exam.split("검사코드", -1).length).isGreaterThan(3);
        assertThat(fee).contains("60,000원", "병원 직인");
    }

    @Test
    @DisplayName("데이터베이스가 서명 정보 일부만 있는 문서와 발급자 없는 문서를 받지 않는다")
    void databaseRefusesHalfSigned() {
        // given
        Long desk = member("desk", "STAFF");
        Long fee = issue(desk, SignedDocumentKind.FEE_DETAIL, paid(null)).signedId();
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        Long visit = issue(doctor(), SignedDocumentKind.VISIT_CONFIRMATION, confirmation(patientNo, null)).signedId();

        // when then
        for (String column : List.of("signature_id", "signer_id", "signer_name", "license_number")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE signed_document SET " + column + " = NULL WHERE signed_id = ?", visit))
                    .as(column).isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update("UPDATE signed_document SET signer_name = '정해인' WHERE signed_id = ?", fee)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE signed_document SET issued_by = NULL WHERE signed_id = ?", fee)).isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("문서 목록은 진료 기간으로 찾고 역할이 볼 수 있는 종류만 준다")
    void searchesByTreatmentPeriod() {
        // given
        Long desk = member("desk", "STAFF");
        Long records = member("records", "MEDICAL_RECORDS");
        Long patientNo = patient();
        visit(patientNo, "2026-12-01 10:00:00", "COMPLETED");
        Long confirmationId = confirmation(patientNo, null);
        Long paymentId = paid(null);
        jdbc.update("UPDATE treatments SET treatment_date = '2026-12-20 23:30:00' WHERE treatment_id = (SELECT treatment_id FROM payment WHERE payment_id = ?)", paymentId);
        Long treatmentId = treatment(patient());
        jdbc.update("UPDATE treatments SET treatment_date = '2026-12-21 09:00:00' WHERE treatment_id = ?", treatmentId);
        resultService.confirm(doctor(), result(treatmentId, "혈색소", "13.5", null, null));

        // when then
        assertThat(found(desk, SignedDocumentKind.VISIT_CONFIRMATION, "2026-12-15", "2026-12-15")).containsExactly(confirmationId);
        assertThat(found(desk, SignedDocumentKind.VISIT_CONFIRMATION, "2027-01-01", "2027-01-02")).isEmpty();
        assertThat(found(desk, SignedDocumentKind.FEE_DETAIL, "2026-12-20", "2026-12-20")).containsExactly(paymentId);
        assertThat(found(desk, SignedDocumentKind.FEE_DETAIL, "2026-12-21", "2026-12-21")).isEmpty();
        assertThat(found(records, SignedDocumentKind.EXAM_RESULT, "2026-12-21", "2026-12-21")).containsExactly(treatmentId);
        assertThatThrownBy(() -> found(desk, SignedDocumentKind.EXAM_RESULT, "2026-12-21", "2026-12-21")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> found(records, SignedDocumentKind.FEE_DETAIL, "2026-12-20", "2026-12-20")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> found(desk, SignedDocumentKind.FEE_DETAIL, "2026-12-21", "2026-12-20")).isInstanceOf(BusinessException.class);
    }

    private List<Long> found(Long userId, SignedDocumentKind kind, String from, String to) {
        return searchService.sources(userId, kind, new MedicalDocumentSearch(null, null, null, LocalDate.parse(from), LocalDate.parse(to),
                null, null, null, null), PageRequest.of(0, 20)).getContent().stream().map(MedicalDocumentItem::sourceId).toList();
    }

    private void assertProblem(Long desk, Long paymentId, String expected) {
        SignedPreviewResponse preview = documentService.preview(desk, SignedDocumentKind.FEE_DETAIL, paymentId);
        assertThat(preview.problems()).anyMatch(problem -> problem.contains(expected));
        assertThatThrownBy(() -> documentService.issue(desk, new SignedDocumentRequest(SignedDocumentKind.FEE_DETAIL, paymentId,
                preview.contentSha256(), null))).isInstanceOf(BusinessException.class);
    }

    private SignedDocumentRequest ready(Long userId, SignedDocumentKind kind, Long sourceId) {
        SignedPreviewResponse preview = documentService.preview(userId, kind, sourceId);
        assertThat(preview.problems()).isEmpty();
        return new SignedDocumentRequest(kind, sourceId, preview.contentSha256(), preview.signatureId());
    }

    private SignedDocumentResponse issue(Long userId, SignedDocumentKind kind, Long sourceId) {
        return documentService.issue(userId, ready(userId, kind, sourceId));
    }

    private Long visit(Long patientNo, String at, String status) {
        Long treatmentId = treatment(patientNo);
        jdbc.update("UPDATE treatments SET treatment_date = ?, treatment_status = ? WHERE treatment_id = ?", at, status, treatmentId);
        jdbc.update("UPDATE check_in SET check_in_date = ?, checkin_day = DATE(?) WHERE patient_no = ? AND checkin_day = CURRENT_DATE", at, at, patientNo);
        return treatmentId;
    }

    private Long confirmation(Long patientNo, Integer revision) {
        return confirmationService.write(doctor(), patientNo, period("보험 청구", revision)).confirmationId();
    }

    private static VisitConfirmationRequest period(String purpose, Integer revision) {
        return new VisitConfirmationRequest(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 30), purpose, revision);
    }

    private Long paid(String coverage) {
        Long treatmentId = treatment(patient());
        jdbc.update("INSERT IGNORE INTO medical_type (intt_cd, is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (?, b'1', 'AA154', 10000, '진찰료')", HOME);
        jdbc.update("INSERT INTO medical_fee (intt_cd, medical_fee_amount, quantity, medical_type_id, treatment_id, coverage_kind) "
                + "SELECT ?, 10000, 2, MAX(medical_type_id), ?, ? FROM medical_type WHERE medical_type_code = 'AA154'", HOME, treatmentId, coverage);
        jdbc.update("INSERT INTO payment (intt_cd, created_date, payment_date, payment_status, payment_method, payment_total_amount, payment_self_pay, "
                + "payment_insurance_money, payment_current_money, payment_remain_money, payment_amount, received_checked, patient_no, treatment_id) "
                + "SELECT ?, NOW(6), NOW(6), 'PAID', 'CASH', 20000, 6000, 14000, 6000, 0, 6000, b'1', patient_no, treatment_id FROM treatments WHERE treatment_id = ?",
                HOME, treatmentId);
        return jdbc.queryForObject("SELECT MAX(payment_id) FROM payment", Long.class);
    }

    private static PaymentUpdateRequest additional() {
        PaymentUpdateRequest request = new PaymentUpdateRequest();
        request.setConfirmedSelfPay(6000L);
        request.setConfirmedRemainMoney(4000L);
        request.setPaymentAmount(1000L);
        request.setPaymentMethod(PaymentMethod.CASH);
        return request;
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void allowFeeChanges() {
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                + "SELECT intt_cd, id, 'POLICY_MANAGE', 1, id, NOW(6), '진료비 정정 담당' FROM `user` u WHERE role = 'STAFF' AND intt_cd = ? "
                + "AND NOT EXISTS (SELECT 1 FROM finance_permission_grant g WHERE g.user_id = u.id AND g.permission = 'POLICY_MANAGE')", HOME);
    }

    private Runnable feeChange(String change, Long paymentId) {
        allowFeeChanges();
        Long treatmentId = treatmentOf(paymentId);
        Long feeId = onlyFee(treatmentId);
        jdbc.update("INSERT IGNORE INTO medical_type (intt_cd, is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (?, b'1', 'D2200', 5000, '일반혈액검사')", HOME);
        Long added = jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = 'D2200'", Long.class);
        return switch (change) {
            case "수정" -> () -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, 3, null));
            case "삭제" -> () -> medicalFeeService.deleteMedicalFee(feeId, "잘못 등록함");
            default -> () -> medicalFeeService.createMedicalFee(new MedicalFeeRequest(added, 1), treatmentId);
        };
    }

    private Long treatmentOf(Long paymentId) {
        return jdbc.queryForObject("SELECT treatment_id FROM payment WHERE payment_id = ?", Long.class, paymentId);
    }

    private Long onlyFee(Long treatmentId) {
        return jdbc.queryForObject("SELECT medical_fee_id FROM medical_fee WHERE treatment_id = ?", Long.class, treatmentId);
    }

    private void total(Long paymentId, long total, long selfPay) {
        jdbc.update("UPDATE payment SET payment_total_amount = ?, payment_self_pay = ?, payment_insurance_money = ?, payment_current_money = ? WHERE payment_id = ?",
                total, selfPay, total - selfPay, selfPay, paymentId);
    }

    private String reason(Long signedId) {
        return jdbc.queryForObject("SELECT CONCAT_WS(' ', status, cancel_reason) FROM signed_document WHERE signed_id = ?", String.class, signedId);
    }

    private Long unpaid() {
        Long paymentId = paid(null);
        jdbc.update("UPDATE payment SET payment_status = 'UNPAID', payment_method = NULL, payment_current_money = 0, payment_remain_money = 6000, "
                + "received_checked = b'0' WHERE payment_id = ?", paymentId);
        return paymentId;
    }

    private Long result(Long treatmentId, String name, String value, String unit, String range) {
        jdbc.update("INSERT INTO examination (intt_cd, examination_location, examination_name, examination_price, examination_type, examination_code, "
                + "result_unit, reference_range) VALUES (?, '검사실', ?, 1000, '혈액', 'D0002', ?, ?)", HOME, name, unit, range);
        jdbc.update("INSERT INTO examination_result (intt_cd, examination_date, examination_normal, examination_result, examination_id, patient_no, treatment_id) "
                + "SELECT ?, '2026-12-30', b'1', ?, (SELECT MAX(examination_id) FROM examination), patient_no, treatment_id FROM treatments WHERE treatment_id = ?",
                HOME, value, treatmentId);
        return jdbc.queryForObject("SELECT MAX(examination_result_id) FROM examination_result", Long.class);
    }

    private static ExaminationResultUpdateRequest edited(String value) {
        return new ExaminationResultUpdateRequest(null, value, null, null);
    }

    private static void actAs(Long userId, Runnable work) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(userId, null, List.of()));
        try {
            work.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String text(SignedDocumentResponse issued) throws IOException {
        byte[] pdf = documentService.file(issued.issuedBy(), issued.signedId(), DocumentFormat.PDF).content();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private int printed() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_PRINT'", Integer.class);
    }

    private String status(Long signedId) {
        return jdbc.queryForObject("SELECT status FROM signed_document WHERE signed_id = ?", String.class, signedId);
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
