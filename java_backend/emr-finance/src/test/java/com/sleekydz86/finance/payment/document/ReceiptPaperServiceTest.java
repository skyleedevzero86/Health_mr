package com.sleekydz86.finance.payment.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.file.document.PaperPdf;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.service.FeeDetailQuery;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReceiptPaperServiceTest {

    private final FeeDetailQuery fees = mock();
    private final InstitutionService institutions = mock();
    private final ReservationService reservations = mock();
    private final AuditService audits = mock();
    private final PaymentEntity payment = mock();
    private final ReceiptPaperService service = new ReceiptPaperService(fees, institutions, reservations, audits);

    @BeforeEach
    void prepare() {
        TenantContext.setTenantId("T001");
        InstitutionEntity hospital = mock();
        when(hospital.getInstitutionName()).thenReturn("한빛병원");
        when(hospital.getInstitutionAddress()).thenReturn("서울특별시 중구 세종대로 110 한빛타워 12층");
        when(hospital.getInstitutionTel()).thenReturn("02-000-0000");
        when(hospital.getDirectorName()).thenReturn("서이안");
        when(institutions.getInstitutionEntityByCode("T001")).thenReturn(hospital);
        TreatmentEntity treatment = mock(RETURNS_DEEP_STUBS);
        when(treatment.getPatientEntity().getPatientNoValue()).thenReturn(18L);
        when(treatment.getPatientEntity().getPatientName()).thenReturn("임나영");
        when(treatment.getDepartmentEntity().getName()).thenReturn("내과");
        when(treatment.getTreatmentDoc().getName()).thenReturn("정해인");
        when(treatment.getTreatmentType()).thenReturn(TreatmentType.OUTPATIENT);
        when(treatment.getTreatmentDate()).thenReturn(LocalDateTime.of(2026, 12, 28, 9, 30));
        when(payment.getPaymentId()).thenReturn(4L);
        when(payment.getTreatmentEntity()).thenReturn(treatment);
        when(payment.getPaymentDate()).thenReturn(LocalDateTime.of(2026, 12, 28, 10, 20));
        when(payment.getPaymentMethod()).thenReturn(PaymentMethod.CARD);
        when(payment.getCardCompany()).thenReturn("한빛카드");
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.PAID);
        when(payment.getPaymentTotalAmountValue()).thenReturn(30_000L);
        when(payment.getPaymentSelfPayValue()).thenReturn(9_000L);
        when(payment.getPaymentInsuranceMoneyValue()).thenReturn(21_000L);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(9_000L);
        when(payment.getPaymentRemainMoneyValue()).thenReturn(0L);
        when(reservations.findNextVisit(18L)).thenReturn(Optional.empty());
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("영수증은 환자와 항목과 금액과 병원을 한 쪽에 적고 출력 기록을 남긴다")
    void writesOnePage() throws Exception {
        // given
        lines(line("초진 진찰료", 20_000L), line("혈액 검사", 10_000L));

        // when
        byte[] pdf = service.issue(7L, 4L).content();

        // then
        String text = text(pdf);
        assertThat(text).contains("임나영", "내과", "정해인", "202612-4", "30,000", "9,000", "21,000", "20,000", "10,000", "한빛병원", "한빛카드", "2026-12-28 10:20");
        assertThat(text).doesNotContain("적지 않았습니다.", "최초 수납액", "환불액", "취소된 진료");
        verify(audits).logAuditRequired(eq(7L), eq("DOCUMENT_PRINT"), eq("Payment"), eq("4"), any(), any(), any(), any());
        keep("receipt", pdf);
    }

    @Test
    @DisplayName("항목의 합이 총액과 다르면 항목 금액을 적지 않고 까닭을 적는다")
    void hidesItemsWhenSumDiffers() throws Exception {
        // given
        lines(line("초진 진찰료", 20_001L));

        // when
        String text = text(service.issue(7L, 4L).content());

        // then
        assertThat(text).contains("항목별 금액은 적지 않았습니다.", "30,000").doesNotContain("20,001");
    }

    @Test
    @DisplayName("일부를 환불하면 처음 받은 금액과 환불한 금액과 남은 금액을 나누어 한 쪽에 적는다")
    void separatesRefund() throws Exception {
        // given
        lines(line("초진 진찰료", 30_000L));
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.REFUNDED);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(5_500L);
        when(payment.getRefundAmountValue()).thenReturn(3_500L);
        when(payment.getRefundDate()).thenReturn(LocalDateTime.of(2026, 12, 29, 11, 0));

        // when
        byte[] pdf = service.issue(7L, 4L).content();
        String text = text(pdf);
        keep("receipt-refund", pdf);

        // then
        assertThat(text).contains("진료비 계산서·영수증", "최초 수납액\n9,000", "환불액\n3,500", "최종 수납액\n5,500", "환불일 2026-12-29");
    }

    @ParameterizedTest(name = "환불 {1} 남은 금액 {2}")
    @CsvSource({"PAID,0,9000", "REFUNDED,3500,5500"})
    @DisplayName("취소된 진료라도 받은 금액이 남아 있으면 취소 상태와 세 금액을 적은 영수증을 한 쪽으로 준다")
    void givesReceiptForCancelledVisit(PaymentStatus status, long refund, long net) throws Exception {
        // given
        lines(line("초진 진찰료", 30_000L));
        TreatmentEntity treatment = payment.getTreatmentEntity();
        when(treatment.getTreatmentStatus()).thenReturn(TreatmentStatus.CANCELLED);
        when(payment.getPaymentStatus()).thenReturn(status);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(net);
        when(payment.getRefundAmountValue()).thenReturn(refund);

        // when
        ReceiptPaperService.Paper paper = service.issue(7L, 4L);

        // then
        assertThat(paper.name()).isEqualTo("진료비영수증_4");
        assertThat(text(paper.content())).contains("진료비 계산서·영수증", "진료 상태\n취소된 진료", "최초 수납액\n9,000",
                "환불액\n" + String.format("%,d", refund), "최종 수납액\n" + String.format("%,d", net)).doesNotContain("영수증이 아닙니다");
        keep("receipt-cancelled-" + refund, paper.content());
    }

    @ParameterizedTest(name = "진료 상태 {0}")
    @CsvSource({"CANCELLED", "COMPLETED"})
    @DisplayName("모두 환불한 수납은 영수증이 아니라 환불 내역서로 주고 기록도 구분한다")
    void givesRefundStatement(TreatmentStatus visit) throws Exception {
        // given
        lines(line("초진 진찰료", 30_000L));
        TreatmentEntity treatment = payment.getTreatmentEntity();
        when(treatment.getTreatmentStatus()).thenReturn(visit);
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.REFUNDED);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(0L);
        when(payment.getRefundAmountValue()).thenReturn(9_000L);
        when(payment.getRefundDate()).thenReturn(LocalDateTime.of(2026, 12, 29, 11, 0));

        // when
        ReceiptPaperService.Paper paper = service.issue(7L, 4L);

        // then
        assertThat(paper.name()).isEqualTo("진료비환불내역_4");
        assertThat(text(paper.content())).contains("진료비 환불 내역서", "영수증이 아닙니다", "최초 수납액\n9,000", "환불액\n9,000", "최종 수납액\n0", "환불일 2026-12-29")
                .doesNotContain("진료비 계산서·영수증");
        assertThat(text(paper.content()).contains("취소된 진료")).isEqualTo(visit == TreatmentStatus.CANCELLED);
        verify(audits).logAuditRequired(eq(7L), eq("DOCUMENT_PRINT"), eq("Payment"), eq("4"), any(), eq("refund statement format=PDF"), any(), any());
        keep("refund-" + visit, paper.content());
    }

    @Test
    @DisplayName("천만 원이 넘는 금액과 긴 병원 정보도 한 쪽에 적는다")
    void fitsLargeAmounts() throws Exception {
        // given
        lines(line("초진 진찰료", 98_765_432L));
        when(payment.getPaymentTotalAmountValue()).thenReturn(98_765_432L);
        when(payment.getPaymentSelfPayValue()).thenReturn(29_629_630L);
        when(payment.getPaymentInsuranceMoneyValue()).thenReturn(69_135_802L);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(29_629_630L);
        when(payment.getCardCompany()).thenReturn("한빛농업협동조합중앙회카드");
        when(payment.getApprovalNumber()).thenReturn("1234567890123456");
        InstitutionEntity hospital = institutions.getInstitutionEntityByCode("T001");
        when(hospital.getInstitutionAddress()).thenReturn("서울특별시 중구 세종대로 110 한빛타워 12층 ".repeat(3));

        // when
        byte[] pdf = service.issue(7L, 4L).content();

        // then
        assertThat(text(pdf)).contains("98,765,432", "29,629,630", "69,135,802", "1234567890123456");
        keep("receipt-large", pdf);
    }

    @Test
    @DisplayName("일부만 낸 수납도 낸 금액과 내지 않은 금액을 적어 준다")
    void givesPartial() throws Exception {
        // given
        lines(line("초진 진찰료", 30_000L));
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.PARTIAL);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(2_500L);
        when(payment.getPaymentRemainMoneyValue()).thenReturn(6_500L);

        // when
        String text = text(service.issue(7L, 4L).content());

        // then
        assertThat(text).contains("납부한 금액\n2,500", "납부하지 않은 금액\n6,500");
    }

    @ParameterizedTest(name = "{0} 받은 금액 {1} 미확정 {2} 확인 필요 {3}")
    @CsvSource({"UNPAID,0,false,false", "REFUNDED,0,false,false", "CANCELLED,9000,false,false", "PARTIAL,9000,true,false", "PAID,9000,false,true"})
    @DisplayName("받은 금액이 확정되지 않은 수납은 영수증을 만들지 않고 기록도 남기지 않는다")
    void refusesUnsettled(PaymentStatus status, long received, boolean undecided, boolean check) {
        // given
        lines(line("초진 진찰료", 30_000L));
        when(payment.getPaymentStatus()).thenReturn(status);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(received);
        when(payment.isAmountUndecided()).thenReturn(undecided);
        when(payment.isAmountCheckRequired()).thenReturn(check);

        // when
        assertThatThrownBy(() -> service.issue(7L, 4L)).isInstanceOf(BusinessException.class);

        // then
        verifyNoInteractions(audits);
    }

    @Test
    @DisplayName("받은 금액을 확인하지 못한 채 환불한 옛 수납은 영수증도 환불 내역서도 만들지 않는다")
    void refusesUncheckedRefund() {
        // given
        lines(line("초진 진찰료", 30_000L));
        when(payment.getPaymentStatus()).thenReturn(PaymentStatus.REFUNDED);
        when(payment.getPaymentCurrentMoneyValue()).thenReturn(21_000L);
        when(payment.getRefundAmountValue()).thenReturn(9_000L);
        when(payment.isRefundCheckRequired()).thenReturn(true);

        // when
        assertThatThrownBy(() -> service.issue(7L, 4L)).isInstanceOf(BusinessException.class);

        // then
        verifyNoInteractions(audits);
    }

    @ParameterizedTest(name = "{0} 은 {1}")
    @CsvSource({"MRI 뇌 촬영,MRI 진단료", "혈액 검사,검사료", "진단서 발급,제증명료", "x-ray 흉부,영상 진단료", "방사선 촬영,영상 진단료", "상담,기타"})
    @DisplayName("진료비 이름을 화면 영수증과 같은 항목에 맞추고 모르는 이름은 기타로 둔다")
    void matchesScreenItems(String name, String label) {
        // given
        String fee = name;

        // when
        String found = ReceiptPaperService.labelOf(fee);

        // then
        assertThat(found).isEqualTo(label);
    }

    private void lines(FeeDetailQuery.Line... lines) {
        when(fees.detail(4L)).thenReturn(new FeeDetailQuery.Detail(payment, List.of(lines)));
    }

    private static FeeDetailQuery.Line line(String name, long amount) {
        return new FeeDetailQuery.Line(1L, "A", name, amount, 1, amount, null);
    }

    private static void keep(String name, byte[] pdf) throws Exception {
        String folder = System.getenv("HM_PAPER_OUT");
        if (folder != null) {
            Files.createDirectories(Path.of(folder));
            Files.write(Path.of(folder, name + ".pdf"), pdf);
        }
    }

    private String text(byte[] pdf) throws Exception {
        assertThat(PaperPdf.pages(pdf, null)).hasSize(1);
        PaperSheet sheet = ReceiptPaperService.sheet(fees.detail(4L), institutions.getInstitutionEntityByCode("T001"), null, "2027년 1월 1일");
        return sheet.title() + "\n" + sheet.blocks().stream()
                .map(PaperSheet.Grid.class::cast).flatMap(grid -> grid.rows().stream()).flatMap(List::stream)
                .map(PaperSheet.Cell::text).collect(Collectors.joining("\n"));
    }
}
