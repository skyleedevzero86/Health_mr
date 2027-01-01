package com.sleekydz86.finance.payment.document;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentPeriod;
import com.sleekydz86.core.file.document.ListDocument;
import com.sleekydz86.core.file.document.ListDocumentRequest;
import com.sleekydz86.core.file.document.ListDocumentService;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "수납 문서")
@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentDocumentController {

    private static final String UNDECIDED = "금액 미확정";

    static final ListDocument PAYMENTS = new ListDocument("수납 내역", "Payment", """
            SELECT p.paymentId, pt.patientNo.value, pt.patientName, t.treatmentId,
                CASE WHEN p.paymentStatus IN (com.sleekydz86.finance.type.PaymentStatus.UNPAID, com.sleekydz86.finance.type.PaymentStatus.PARTIAL)
                        AND (p.paymentSelfPay.value IS NULL OR p.paymentRemainMoney.value IS NULL) THEN '금액 미확정'
                    WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.UNPAID THEN '미수납'
                    WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.PARTIAL THEN '일부 수납'
                    WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.PAID THEN '수납 완료'
                    WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.REFUNDED THEN '환불'
                    ELSE '취소' END,
                p.paymentTotalAmount.value, p.paymentSelfPay.value, p.paymentInsuranceMoney.value,
                p.paymentCurrentMoney.value, p.paymentRemainMoney.value, p.paymentMethod, p.paymentDate
            FROM Payment p LEFT JOIN p.patientEntity pt LEFT JOIN p.treatmentEntity t
            WHERE p.inttCd = :inttCd AND p.paymentDate >= :start AND p.paymentDate < :end
              AND (:patientNo IS NULL OR pt.patientNo.value = :patientNo)
              AND (:status IS NULL OR p.paymentStatus = :status)
              AND (:undecided IS NULL
                OR p.paymentStatus IN (com.sleekydz86.finance.type.PaymentStatus.UNPAID, com.sleekydz86.finance.type.PaymentStatus.PARTIAL)
                AND ((:undecided = true AND (p.paymentSelfPay.value IS NULL OR p.paymentRemainMoney.value IS NULL))
                  OR (:undecided = false AND p.paymentSelfPay.value IS NOT NULL AND p.paymentRemainMoney.value IS NOT NULL)))
            ORDER BY p.paymentDate, p.paymentId
            """,
            List.of(DocumentColumn.center("수납번호", 19), DocumentColumn.center("환자번호", 20), DocumentColumn.center("환자명", 24),
                    DocumentColumn.center("진료번호", 19), DocumentColumn.center("상태", 21),
                    DocumentColumn.right("총금액", 21), DocumentColumn.right("본인부담금", 21), DocumentColumn.right("보험금", 21),
                    DocumentColumn.right("받은 금액", 21), DocumentColumn.right("남은 금액", 21),
                    DocumentColumn.center("결제 수단", 21), DocumentColumn.center("일시", 34)),
            Map.of(PaymentStatus.UNPAID, "미수납", PaymentStatus.PARTIAL, "일부 수납", PaymentStatus.PAID, "수납 완료",
                    PaymentStatus.REFUNDED, "환불", PaymentStatus.CANCELLED, "취소",
                    PaymentMethod.CASH, "현금", PaymentMethod.CARD, "카드", PaymentMethod.BANK_TRANSFER, "계좌 이체",
                    PaymentMethod.MOBILE, "모바일 결제"));

    private final ListDocumentService listDocumentService;
    private final DocumentExporter documentExporter;
    private final PatientService patientService;
    private final ReceiptPaperService receiptPaperService;

    @Operation(summary = "진료비 영수증 PDF 받기",
            description = "환자에게 드리는 진료비 계산서와 영수증을 PDF 로 준다. 받은 금액이 확정된 수납만 되고 취소했거나 금액이 정해지지 않은 수납은 거절한다. "
                    + "진료가 취소됐어도 받은 금액이 남아 있으면 주고 취소된 진료라고 적는다. 모두 환불했으면 영수증이 아니라 환불 내역서를 준다. "
                    + "받을 때마다 지금 수납 내용으로 새로 만들며 병원에 따로 보관하지 않는다. 누가 받았는지 출력 기록을 남긴다")
    @GetMapping(value = "/{paymentId}/receipt", produces = MediaType.APPLICATION_PDF_VALUE)
    @AuthRole({ "STAFF", "ADMIN" })
    public void receipt(@AuthUser Long userId, @PathVariable Long paymentId, HttpServletResponse response) throws IOException {
        ReceiptPaperService.Paper paper = receiptPaperService.issue(userId, paymentId);
        documentExporter.send(paper.content(), DocumentFormat.PDF, paper.name(), response);
    }

    @Operation(summary = "수납 내역 문서 내려받기",
            description = "엑셀이나 PDF 나 한글이나 워드 문서로 준다. 하루나 최대 7일이나 한 달 전체만 고를 수 있다. "
                    + "한 번에 3,000건까지 만들고 누가 받았는지 조회 기록을 남긴다. "
                    + "본인 부담금이 정해지지 않은 수납은 금액을 0 이 아니라 빈칸으로 적는다")
    @GetMapping("/document")
    @AuthRole({ "STAFF", "ADMIN" })
    public void payments(
            @AuthUser Long userId,
            @Parameter(description = "xlsx, pdf, hwp, docx 가운데 하나") @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) PaymentStatus status,
            @Parameter(description = "본인 부담금이 정해지지 않은 수납만 넣을지. false 는 정해진 수납만")
            @RequestParam(required = false) Boolean amountUndecided,
            @RequestParam(required = false) String reason,
            HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        DocumentPeriod period = DocumentPeriod.of(startDate, endDate);
        if (patientNo != null) {
            patientService.getPatientInInstitution(patientNo);
        }
        boolean open = status == null || status == PaymentStatus.UNPAID || status == PaymentStatus.PARTIAL;
        Boolean undecided = open ? amountUndecided : null;
        Map<String, Object> filters = new HashMap<>();
        filters.put("patientNo", patientNo);
        filters.put("status", status);
        filters.put("undecided", undecided);
        String statusText = Boolean.TRUE.equals(undecided) ? UNDECIDED : PAYMENTS.label(status);
        documentExporter.send(
                listDocumentService.read(PAYMENTS, new ListDocumentRequest(userId, chosen, period, filters, statusText, reason)),
                chosen, period.fileName(PAYMENTS.title()), response);
    }
}
