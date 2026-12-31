package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentStatus;
import com.sleekydz86.finance.payment.service.FeeDetailQuery;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FeeDetailPaperSource implements PaperSource {

    private final FeeDetailQuery feeQuery;
    private final InstitutionService institutionService;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.FEE_DETAIL;
    }

    @Override
    public void lock(Long sourceId) {
        feeQuery.lock(sourceId);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        FeeDetailQuery.Detail detail = feeQuery.detail(sourceId);
        PaymentEntity payment = detail.payment();
        TreatmentEntity treatment = payment.getTreatmentEntity();
        PatientEntity patient = treatment.getPatientEntity();
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        String day = String.valueOf(treatment.getTreatmentDate().toLocalDate());
        PaperSheet sheet = new PaperSheet("진료비 세부산정내역서", "수납 " + sourceId, PaperSheet.Style.STATEMENT, List.of(
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("환자등록번호"), Cell.value(String.valueOf(patient.getPatientNoValue())),
                                Cell.label("환자성명"), Cell.value(patient.getPatientName()),
                                Cell.label("진 료 일"), Cell.value(day)),
                        List.of(Cell.label("진 료 과"), Cell.value(treatment.getDepartmentEntity() == null ? ""
                                        : treatment.getDepartmentEntity().getName()),
                                Cell.label("담당의사"), Cell.value(treatment.getTreatmentDoc().getName()),
                                Cell.label("수납상태"), Cell.value(status(payment))))),
                new PaperSheet.Table(List.of(DocumentColumn.center("일자", 10), DocumentColumn.center("코드", 10),
                        DocumentColumn.left("명칭", 24), DocumentColumn.right("금액", 10), DocumentColumn.center("수량", 5),
                        DocumentColumn.right("총액", 11), DocumentColumn.center("급여 구분", 12),
                        DocumentColumn.center("본인부담금", 9), DocumentColumn.center("공단부담금", 9)),
                        detail.lines().stream().map(line -> List.of(day, line.code(), line.name(), PaperText.won(line.price()),
                                String.valueOf(line.quantity()), PaperText.won(line.amount()), coverage(line.coverage()),
                                PaperText.MISSING, PaperText.MISSING)).toList(), 6),
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("진료비 총액"), Cell.value(PaperText.won(payment.getPaymentTotalAmountValue())),
                                Cell.label("본인부담금 합계"), Cell.value(PaperText.won(payment.getPaymentSelfPayValue())),
                                Cell.label("공단부담금 합계"), Cell.value(PaperText.won(payment.getPaymentInsuranceMoneyValue()))),
                        List.of(Cell.label("감면 금액"), Cell.value(discountText(payment)),
                                Cell.label("발급 당시 수납액"), Cell.value(PaperText.won(received(payment))),
                                Cell.label("환불 금액"), Cell.value(PaperText.won(orZero(payment.getRefundAmountValue())))),
                        List.of(Cell.label("남은 금액"), Cell.value(PaperText.won(payment.getPaymentRemainMoneyValue())).across(5)))),
                new PaperSheet.Section("안내", "항목마다의 본인부담금과 공단부담금은 저장된 값이 없어 미제공으로 적고 전체 합계만 적었습니다. "
                        + "환불은 청구 금액에서 빼지 않고 따로 적었습니다. "
                        + "수납상태와 수납액과 환불 금액과 남은 금액은 발급 일시 기준이며 그 뒤에 받거나 돌려준 금액은 들어 있지 않습니다.", false, 24),
                new PaperSheet.Grid(List.of(60, 12, 28), List.of(
                        List.of(Cell.plain("", Align.LEFT), Cell.plain("발급 일시", Align.RIGHT), Cell.issued(Align.LEFT)))),
                new PaperSheet.Grid(List.of(145, 330, 145, 380), List.of(
                        List.of(Cell.label("요양기관 명칭"), Cell.value(hospital.getInstitutionName()).across(3)),
                        List.of(Cell.label("주     소"), Cell.value(hospital.getInstitutionAddress()),
                                Cell.label("병원 직인"), Cell.value(""))))),
                new PaperSheet.Signer("", "", hospital.getInstitutionName(), hospital.getInstitutionAddress(),
                        hospital.getInstitutionTel()));
        return new PaperDraft(null, patient.getPatientNoValue(), sheet, problems(detail));
    }

    private static List<String> problems(FeeDetailQuery.Detail detail) {
        PaymentEntity payment = detail.payment();
        List<String> problems = new ArrayList<>();
        if (payment.getPaymentStatus() == PaymentStatus.CANCELLED) {
            problems.add("취소된 수납의 세부산정내역서는 발급할 수 없습니다.");
        }
        if (payment.getTreatmentEntity().getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            problems.add("취소된 진료의 세부산정내역서는 발급할 수 없습니다.");
        }
        if (detail.lines().isEmpty()) {
            problems.add("입력한 진료비 항목이 없습니다.");
        }
        if (payment.getPaymentTotalAmountValue() == null || payment.getPaymentSelfPayValue() == null
                || payment.getPaymentInsuranceMoneyValue() == null || payment.isAmountUndecided()) {
            problems.add("금액이 정해지지 않은 수납입니다.");
        } else if (detail.sum() != payment.getPaymentTotalAmountValue()) {
            problems.add("항목 합계와 수납에 저장된 총액이 다릅니다. 진료비와 수납을 먼저 확인해 주세요.");
        }
        Long discount = discount(payment);
        if (discount != null && (discount < 0 || discount > 0 && payment.getContractDiscountRate() != null
                && payment.getContractDiscountRate() == 0)) {
            problems.add("저장된 총액과 부담금 합계가 맞지 않습니다. 수납을 먼저 확인해 주세요.");
        }
        if (payment.isAmountCheckRequired()) {
            problems.add("받은 금액 확인이 필요한 수납입니다. 실제 결제 내역을 먼저 확인해 주세요.");
        }
        return problems;
    }

    private static String discountText(PaymentEntity payment) {
        Long discount = discount(payment);
        return discount != null && discount > 0 && payment.getContractDiscountRate() == null ? PaperText.MISSING : PaperText.won(discount);
    }

    private static Long discount(PaymentEntity payment) {
        Long total = payment.getPaymentTotalAmountValue();
        Long selfPay = payment.getPaymentSelfPayValue();
        Long insurance = payment.getPaymentInsuranceMoneyValue();
        return total == null || selfPay == null || insurance == null ? null : total - selfPay - insurance;
    }

    private static Long received(PaymentEntity payment) {
        return payment.getPaymentCurrentMoneyValue() == null ? null
                : payment.getPaymentCurrentMoneyValue() + orZero(payment.getRefundAmountValue());
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private static String status(PaymentEntity payment) {
        return switch (payment.getPaymentStatus()) {
            case UNPAID -> "미수납";
            case PARTIAL -> "일부 수납";
            case PAID -> "완납";
            case CANCELLED -> "취소";
            case REFUNDED -> "환불";
        };
    }

    private static String coverage(CoverageKind coverage) {
        return coverage == null ? PaperText.MISSING : coverage.title();
    }
}
