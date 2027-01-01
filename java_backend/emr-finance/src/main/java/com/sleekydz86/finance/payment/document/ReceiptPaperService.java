package com.sleekydz86.finance.payment.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.PaperPdf;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.file.document.PaperSheet.Grid;
import com.sleekydz86.core.file.document.PaperSheet.Kind;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.service.FeeDetailQuery;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReceiptPaperService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");
    private static final DateTimeFormatter ISSUED = DateTimeFormatter.ofPattern("yyyy년 M월 d일");
    private static final String OTHER = "기타";
    private static final List<Integer> BODY = List.of(24, 104, 58, 58, 58, 26, 34, 90, 58);
    private static final List<Integer> SIX = List.of(80, 110, 60, 100, 60, 100);

    public record Paper(byte[] content, String name) {
    }

    private record Item(boolean basic, String label, List<String> words) {
    }

    private static final List<Item> ITEMS = List.of(
            optional("CT 진단료", "CT"), optional("MRI 진단료", "MRI"), optional("PET 진단료", "PET"),
            optional("초음파 진단료", "초음파"), optional("보철 · 교정료", "보철", "교정"), optional("제증명료", "증명", "진단서"),
            basic("예약 진찰료", "예약"), basic("진찰료", "진찰", "초진", "재진"), basic("입원료", "입원"), basic("식대", "식대"),
            basic("투약 및 조제료", "투약", "조제", "약품"), basic("주사료", "주사"), basic("마취료", "마취"),
            basic("처치 및 수술료", "처치", "수술"), basic("검사료", "검사"),
            basic("영상 진단료", "영상", "엑스레이", "방사선 촬영", "X-RAY"), basic("방사선 치료료", "방사선"),
            basic("치료 재료대", "재료"), basic("재활 및 물리치료료", "재활", "물리"), basic("정신 요법료", "정신"),
            basic("전혈 및 혈액성분제제료", "수혈", "전혈"));

    private final FeeDetailQuery feeDetailQuery;
    private final InstitutionService institutionService;
    private final ReservationService reservationService;
    private final AuditService auditService;

    @Transactional
    public Paper issue(Long userId, Long paymentId) {
        FeeDetailQuery.Detail detail = feeDetailQuery.detail(paymentId);
        requireReceipt(detail.payment());
        PatientEntity patient = detail.payment().getTreatmentEntity().getPatientEntity();
        ReservationEntity next = reservationService.findNextVisit(patient.getPatientNoValue()).orElse(null);
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        byte[] content;
        try {
            String issued = LocalDate.now().format(ISSUED);
            content = PaperPdf.write(sheet(detail, hospital, next, issued), null, issued, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        auditService.logAuditRequired(userId, "DOCUMENT_PRINT", "Payment", String.valueOf(paymentId), null,
                (fullyRefunded(detail.payment()) ? "refund statement" : "receipt") + " format=PDF", null, null);
        return new Paper(content, (fullyRefunded(detail.payment()) ? "진료비환불내역_" : "진료비영수증_") + paymentId);
    }

    private static void requireReceipt(PaymentEntity payment) {
        boolean received = payment.getPaymentStatus() == PaymentStatus.PAID || zero(payment.getPaymentCurrentMoneyValue()) > 0
                || fullyRefunded(payment);
        if (!received || payment.getPaymentStatus() == PaymentStatus.CANCELLED || payment.isAmountUndecided()
                || payment.isAmountCheckRequired() || payment.isRefundCheckRequired()) {
            throw new BusinessException("받은 금액이 확정된 수납만 영수증을 뽑을 수 있습니다.");
        }
    }

    private static boolean fullyRefunded(PaymentEntity payment) {
        return zero(payment.getPaymentCurrentMoneyValue()) == 0 && zero(payment.getRefundAmountValue()) > 0;
    }

    private static boolean cancelled(PaymentEntity payment) {
        return payment.getTreatmentEntity().getTreatmentStatus() == TreatmentStatus.CANCELLED;
    }

    static PaperSheet sheet(FeeDetailQuery.Detail detail, InstitutionEntity hospital, ReservationEntity next, String issued) {
        PaymentEntity payment = detail.payment();
        TreatmentEntity treatment = payment.getTreatmentEntity();
        PatientEntity patient = treatment.getPatientEntity();
        boolean inpatient = treatment.getTreatmentType() == TreatmentType.INPATIENT;
        boolean matches = !detail.lines().isEmpty() && payment.getPaymentTotalAmountValue() != null
                && detail.sum() == payment.getPaymentTotalAmountValue();
        boolean allReturned = fullyRefunded(payment);
        String note = (allReturned ? "받은 금액을 모두 돌려드린 환불 내역이며 영수증이 아닙니다. " : "")
                + (zero(payment.getRefundAmountValue()) > 0 ? "최초 수납액은 환불액을 빼기 전 받은 금액의 합계입니다. " : "") + (detail.lines().isEmpty() || matches ? "" : "진료비 항목의 합이 총액과 달라 항목별 금액은 적지 않았습니다. ")
                + "결제 수단의 ○ 는 마지막으로 낸 방법입니다. 항목이 여러 개면 본인부담금과 공단부담금은 합계에만 적습니다.";
        return new PaperSheet(allReturned ? "진료비 환불 내역서" : "진료비 계산서·영수증", "수납 " + payment.getPaymentId(), PaperSheet.Style.RECEIPT, List.of(
                new Grid(SIX, withVisitState(payment, List.of(
                        List.of(Cell.label("환자등록번호"), Cell.value(String.valueOf(patient.getPatientNoValue())),
                                Cell.label("환자 성명"), Cell.value(patient.getPatientName()),
                                Cell.label("환자구분"), Cell.value("")),
                        List.of(Cell.label("진료기간"), Cell.value(String.valueOf(treatment.getTreatmentDate().toLocalDate())),
                                Cell.label("진료과목"), Cell.value(treatment.getDepartmentEntity() == null ? ""
                                        : treatment.getDepartmentEntity().getName()),
                                Cell.label("진료의사"), Cell.value(treatment.getTreatmentDoc() == null ? "" : treatment.getTreatmentDoc().getName())),
                        List.of(Cell.label("영수증번호"), Cell.value(payment.getPaymentDate().format(MONTH) + "-" + payment.getPaymentId()),
                                Cell.label("질병군번호"), Cell.value(""), Cell.label("병실"), Cell.value("")),
                        List.of(Cell.label("야간(공휴일)"), Cell.value("□야간  □공휴일"), Cell.label("구분"),
                                Cell.value(check(!inpatient) + "외래  " + check(inpatient) + "입원  □퇴원  □중간").across(3))))),
                new Grid(BODY, body(payment, matches ? sums(detail.lines()) : Map.of())),
                new Grid(SIX, List.of(
                        List.of(Cell.label("요양기관 종류"), Cell.value("□의원급·보건기관  □병원급  □종합병원  □상급종합병원").across(5)),
                        List.of(Cell.label("사업자등록번호"), Cell.value(""), Cell.label("상호"), Cell.value(hospital.getInstitutionName()),
                                Cell.label("전화번호"), Cell.value(hospital.getInstitutionTel())),
                        List.of(Cell.label("사업장 소재지"), Cell.value(hospital.getInstitutionAddress()).across(3),
                                Cell.label("대표자"), Cell.value(text(hospital.getDirectorName()) + " (인)")),
                        List.of(Cell.label("발행일"), Cell.value(issued).across(5)))),
                Grid.line(Cell.plain(note, Align.LEFT)),
                new Grid(SIX, List.of(
                        List.of(Cell.label("진료 예약증"), Cell.value(next == null ? "예약 없음" : next.getReservationDate().format(TIME)),
                                Cell.label("진료의사"), Cell.value(next == null || next.getUserEntity() == null ? "" : next.getUserEntity().getName()),
                                Cell.label("변경과 취소"), Cell.value(hospital.getInstitutionTel())),
                        List.of(Cell.label("수납 후 안내"), Cell.value("처방이 있으면 처방전을 받아 약국으로 가 주십시오.").across(3),
                                Cell.label("약번호"), Cell.value(""))))),
                new PaperSheet.Signer("", "", hospital.getInstitutionName(), hospital.getInstitutionAddress(), hospital.getInstitutionTel()));
    }

    private static List<List<Cell>> withVisitState(PaymentEntity payment, List<List<Cell>> rows) {
        if (!cancelled(payment)) {
            return rows;
        }
        List<List<Cell>> all = new ArrayList<>(rows);
        all.add(List.of(Cell.label("진료 상태"), Cell.value("취소된 진료").across(5)));
        return all;
    }

    private static List<List<Cell>> body(PaymentEntity payment, Map<String, Long> sums) {
        List<List<Cell>> left = new ArrayList<>(List.of(
                List.of(Cell.label("항목").across(2).down(3), Cell.label("금액").down(3), Cell.label("급여").across(3), Cell.label("비급여").down(3)),
                List.of(Cell.label("일부 본인부담").across(2), Cell.label("전액\n본인").down(2)),
                List.of(Cell.label("본인부담"), Cell.label("공단부담"))));
        for (boolean basic : new boolean[]{true, false}) {
            List<Item> items = ITEMS.stream().filter(item -> item.basic() == basic).toList();
            for (Item item : items) {
                List<Cell> row = new ArrayList<>();
                if (item == items.get(0)) {
                    row.add(Cell.label(basic ? "기본\n항목" : "선택\n항목").down(items.size()));
                }
                row.add(labelLeft(item.label()));
                row.addAll(money(item.label(), payment, sums));
                left.add(row);
            }
        }
        List<Cell> other = new ArrayList<>(List.of(labelLeft(OTHER).across(2)));
        other.addAll(money(OTHER, payment, sums));
        left.add(other);
        left.add(List.of(Cell.label("합계").across(2), won(payment.getPaymentTotalAmountValue()), won(payment.getPaymentSelfPayValue()),
                won(payment.getPaymentInsuranceMoneyValue()), won(null), won(null)));
        List<List<Cell>> right = side(payment);
        List<List<Cell>> rows = new ArrayList<>();
        for (int i = 0; i < left.size(); i++) {
            List<Cell> row = new ArrayList<>(left.get(i));
            row.addAll(i < right.size() ? right.get(i) : List.of(Cell.value("").across(2)));
            rows.add(row);
        }
        return rows;
    }

    private static List<List<Cell>> side(PaymentEntity payment) {
        long net = zero(payment.getPaymentCurrentMoneyValue());
        long refunded = zero(payment.getRefundAmountValue());
        List<List<Cell>> rows = new ArrayList<>();
        rows.add(List.of(Cell.label("금액 산정 내역").across(2)));
        rows.add(List.of(Cell.label("진료비 총액"), won(payment.getPaymentTotalAmountValue())));
        rows.add(List.of(Cell.label("공단부담 총액"), won(payment.getPaymentInsuranceMoneyValue())));
        rows.add(List.of(Cell.label("환자부담 총액"), won(payment.getPaymentSelfPayValue())));
        for (PaymentMethod method : List.of(PaymentMethod.CARD, PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER, PaymentMethod.MOBILE)) {
            rows.add(List.of(labelLeft(name(method)), new Cell(Kind.VALUE, payment.getPaymentMethod() == method ? "○" : "", 1, 1, Align.CENTER)));
        }
        boolean split = refunded > 0 || cancelled(payment);
        if (split) {
            rows.add(List.of(Cell.label("최초 수납액"), won(net + refunded)));
            rows.add(List.of(Cell.label("환불액"), won(refunded)));
        }
        rows.add(List.of(Cell.label(split ? "최종 수납액" : "납부한 금액"), won(net)));
        if (refunded > 0) {
            rows.add(List.of(new Cell(Kind.VALUE, payment.getRefundDate() == null ? "환불일"
                    : "환불일 " + payment.getRefundDate().toLocalDate(), 2, 1, Align.CENTER)));
        }
        rows.add(List.of(Cell.label("납부하지 않은 금액"), won(payment.getPaymentStatus() == PaymentStatus.REFUNDED ? null : payment.getPaymentRemainMoneyValue())));
        rows.add(List.of(Cell.label("현금영수증 (    )").across(2)));
        rows.add(List.of(labelLeft("신분확인번호"), Cell.value("")));
        rows.add(List.of(labelLeft("현금승인번호"), Cell.value("")));
        rows.add(List.of(Cell.label("신용카드 매출전표").across(2)));
        rows.add(List.of(labelLeft("카드 종류"), Cell.value(payment.getCardCompany())));
        rows.add(List.of(labelLeft("승인 번호"), Cell.value(payment.getApprovalNumber())));
        rows.add(List.of(labelLeft("할부"), Cell.value("")));
        rows.add(List.of(labelLeft("서명"), Cell.value("")));
        rows.add(List.of(labelLeft("수납 번호"), Cell.value(String.valueOf(payment.getPaymentId()))));
        rows.add(List.of(Cell.label("수납 일시").across(2)));
        rows.add(List.of(new Cell(Kind.VALUE, payment.getPaymentDate().format(TIME), 2, 1, Align.CENTER)));
        return rows;
    }

    private static List<Cell> money(String label, PaymentEntity payment, Map<String, Long> sums) {
        boolean only = sums.size() == 1 && sums.containsKey(label);
        return List.of(won(sums.get(label)), won(only ? payment.getPaymentSelfPayValue() : null),
                won(only ? payment.getPaymentInsuranceMoneyValue() : null), won(null), won(null));
    }

    static Map<String, Long> sums(List<FeeDetailQuery.Line> lines) {
        return lines.stream().collect(Collectors.groupingBy(line -> labelOf(line.name()), LinkedHashMap::new,
                Collectors.summingLong(FeeDetailQuery.Line::amount)));
    }

    static String labelOf(String name) {
        String upper = text(name).toUpperCase(Locale.ROOT);
        return ITEMS.stream().filter(item -> item.words().stream().anyMatch(upper::contains)).findFirst().map(Item::label).orElse(OTHER);
    }

    private static Item basic(String label, String... words) {
        return new Item(true, label, List.of(words));
    }

    private static Item optional(String label, String... words) {
        return new Item(false, label, List.of(words));
    }

    private static Cell labelLeft(String text) {
        return new Cell(Kind.LABEL, text, 1, 1, Align.LEFT);
    }

    private static Cell won(Long value) {
        return new Cell(Kind.VALUE, value == null ? "" : String.format("%,d", value), 1, 1, Align.RIGHT);
    }

    private static String name(PaymentMethod method) {
        return switch (method) {
            case CARD -> "카드";
            case CASH -> "현금";
            case BANK_TRANSFER -> "계좌 이체";
            case MOBILE -> "모바일";
        };
    }

    private static String check(boolean checked) {
        return checked ? "■" : "□";
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static long zero(Long value) {
        return value == null ? 0 : value;
    }
}
