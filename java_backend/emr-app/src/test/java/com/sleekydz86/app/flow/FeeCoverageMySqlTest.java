package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@EnabledOnMySqlTarget
class FeeCoverageMySqlTest extends FeePaymentMySqlTestSupport {

    private static final String UNKNOWN = "급여 구분이 정해지지 않은 진료비";

    @ParameterizedTest(name = "{0}")
    @CsvSource({"COVERED, 13000, 2600, 10400", "FULL_SELF_PAY, 13000, 10600, 2400", "NON_COVERED, 13000, 10600, 2400"})
    @DisplayName("급여는 부담률만큼 받고 전액본인부담과 비급여는 구분을 그대로 둔 채 전액을 환자에게 받는다")
    void onlyCoveredFeeUsesRate(String kind, long total, long selfPay, long insurance) {
        // given
        Long treatmentId = finishedTreatment();
        addFee(treatmentId, 3_000, "COVERED");
        addFee(treatmentId, 10_000, kind);

        // when
        Long paymentId = registerPayment(treatmentId);

        // then
        assertThat(payment(paymentId)).isEqualTo("UNPAID:" + total + ":" + selfPay + ":0:" + selfPay);
        assertThat(insurance(paymentId)).isEqualTo(insurance);
        assertThat(kinds(treatmentId)).containsExactly("COVERED", kind);
    }

    @Test
    @DisplayName("진료비가 나중에 늘어도 비급여는 부담률을 적용하지 않고 전액을 더한다")
    void lateNonCoveredFeeIsFullyPaidByPatient() {
        // given
        Bill bill = bill(10_000);

        // when
        addFee(bill.treatmentId(), 5_000, "NON_COVERED");

        // then
        until(() -> payment(bill.paymentId()).equals("UNPAID:15000:7000:0:7000"));
    }

    @Test
    @DisplayName("급여 구분이 비어 있으면 급여로 보지 않고 금액을 비워 확인을 기다리며 구분이 정해진 진료비로 바꾸면 금액이 정해진다")
    void unknownCoverageWaitsForCheck() {
        // given
        Long treatmentId = finishedTreatment();
        Long unknown = addFee(treatmentId, 10_000, null);
        Long paymentId = registerPayment(treatmentId);
        String waiting = payment(paymentId);

        // when
        Throwable completing = catchThrowable(() -> complete(paymentId, 2_000, 2_000));
        Throwable partial = catchThrowable(() -> paymentController.updatePayment(paymentId, partial(1_000, 2_000), doctor()));
        List<String> reasons = reasons(treatmentId);
        removeFee(unknown);
        addFee(treatmentId, 10_000, "NON_COVERED");
        until(() -> payment(paymentId).equals("UNPAID:10000:10000:0:10000"));
        complete(paymentId, 10_000, 10_000);

        // then
        assertThat(waiting).isEqualTo("UNPAID:10000:0");
        assertThat(completing).hasMessageContaining(UNKNOWN);
        assertThat(partial).hasMessageContaining(UNKNOWN);
        assertThat(reasons).containsExactly("COVERAGE_UNKNOWN:PENDING");
        assertThat(payment(paymentId)).isEqualTo("PAID:10000:10000:10000:0");
        assertThat(reasons(treatmentId)).noneMatch(reason -> reason.endsWith("PENDING"));
    }

    @Test
    @DisplayName("옛 방식으로 계산한 미수납에 비급여가 있으면 옛 금액으로 받지 않고 다시 계산한 금액을 알려 준다")
    void unpaidBillOfOldRuleIsRecalculatedBeforeCollecting() {
        // given
        Bill bill = oldBill("NON_COVERED");

        // when
        PaymentAmountCheckException notice = catchThrowableOfType(PaymentAmountCheckException.class, () -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:10000:0:10000");
        assertThat(notice.getAmounts()).containsAllEntriesOf(Map.of("paymentTotalAmount", 10_000L, "paymentSelfPay", 10_000L));
        assertThat(collected(bill.paymentId())).isZero();
    }

    @Test
    @DisplayName("옛 방식으로 계산한 미수납의 급여 구분이 비어 있으면 급여로 보지 않고 확인을 기다린다")
    void unpaidBillOfOldRuleWithoutCoverageWaits() {
        // given
        Bill bill = oldBill(null);

        // when
        Throwable refused = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(refused).hasMessageContaining(UNKNOWN);
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:0");
        assertThat(reasons(bill.treatmentId())).containsExactly("COVERAGE_UNKNOWN:PENDING");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(value = {"NON_COVERED", "FULL_SELF_PAY", "없음"}, nullValues = "없음")
    @DisplayName("부담률 기록도 없는 옛 미수납에 급여가 아닌 진료비가 있으면 받지 않고 까닭을 알리며 금액은 그대로 둔다")
    void unpaidBillWithoutRateIsNotCollected(String kind) {
        // given
        Bill bill = oldBill(kind);
        jdbc.update("UPDATE payment SET self_pay_rate = NULL, contract_discount_rate = NULL WHERE payment_id = ?", bill.paymentId());

        // when
        Throwable refused = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // then
        assertThat(refused).hasMessageContaining("본인부담률 기록이 없고").hasMessageContaining("수납하지 않았습니다");
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(reasons(bill.treatmentId())).containsExactly("BASIS_UNKNOWN:PENDING");
        assertThat(collected(bill.paymentId())).isZero();
    }

    @Test
    @DisplayName("부담률 기록이 없는 옛 미수납이라도 모두 급여면 예전처럼 수납된다")
    void unpaidCoveredBillWithoutRateIsCollected() {
        // given
        Bill bill = oldBill("COVERED");
        jdbc.update("UPDATE payment SET self_pay_rate = NULL, contract_discount_rate = NULL WHERE payment_id = ?", bill.paymentId());

        // when
        complete(bill.paymentId(), 2_000, 2_000);

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
    }

    @Test
    @DisplayName("일부 수납한 건에 구분 없는 진료비가 더해지면 환불을 막고 구분을 정해 다시 넣으면 더 받은 돈만 환불된다")
    void partialBillWaitingForCoverageIsNotRefunded() {
        // given
        Bill bill = bill(30_000);
        paymentController.updatePayment(bill.paymentId(), partial(5_000, 6_000), doctor());
        Long unknown = addFee(bill.treatmentId(), 1_000, null);
        until(() -> reasons(bill.treatmentId()).equals(List.of("COVERAGE_UNKNOWN:PENDING")));

        // when
        Throwable refused = catchThrowable(() -> refund(bill.paymentId(), 1_000, "refund-wait-0004"));
        Long refundedWhileWaiting = refunded(bill.paymentId());
        removeFee(unknown);
        changeFee(bill.feeId(), 20_000);
        until(() -> payment(bill.paymentId()).equals("PAID:20000:4000:5000:0"));
        refund(bill.paymentId(), 1_000, "refund-wait-0004");

        // then
        assertThat(refused).hasMessageContaining("급여 구분").hasMessageContaining("환불하지 않았습니다");
        assertThat(refundedWhileWaiting).isZero();
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:20000:4000:4000:0");
        assertThat(refunded(bill.paymentId())).isEqualTo(1_000);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(value = {"NON_COVERED", "FULL_SELF_PAY", "없음"}, nullValues = "없음")
    @DisplayName("옛 방식으로 완납한 수납은 진료비가 바뀌어도 금액과 상태를 그대로 두고 확인할 기록만 남긴다")
    void completedBillOfOldRuleIsNeverChanged(String kind) {
        // given
        Bill bill = oldBill("COVERED");
        complete(bill.paymentId(), 2_000, 2_000);
        makeOld(bill, kind);
        String before = payment(bill.paymentId());

        // when
        addFee(bill.treatmentId(), 1_000, "COVERED");
        until(() -> reasons(bill.treatmentId()).equals(List.of("COVERAGE_UNKNOWN:PENDING")));

        // then
        assertThat(before).isEqualTo("PAID:10000:2000:2000:0");
        assertThat(payment(bill.paymentId())).isEqualTo(before);
        assertThat(collected(bill.paymentId())).isEqualTo(2_000);
    }

    @Test
    @DisplayName("진료비가 바뀌어 다시 계산하는 중에는 까닭을 알리고 환불을 막으며 계산이 끝나면 더 받은 돈만 환불하고 완납으로 남는다")
    void refundWaitsForRecalculation() {
        // given
        Bill bill = bill(30_000);
        complete(bill.paymentId(), 6_000, 6_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 10_000));
        String during = payment(bill.paymentId());

        // when
        Throwable refused = catchThrowable(() -> refund(bill.paymentId(), 4_000, "refund-wait-0001"));
        String untouched = payment(bill.paymentId());
        changeFee(bill.feeId(), 9_999);
        changeFee(bill.feeId(), 10_000);
        until(() -> payment(bill.paymentId()).equals("PAID:10000:2000:6000:0") && reasons(bill.treatmentId()).isEmpty());
        refund(bill.paymentId(), 4_000, "refund-wait-0001");

        // then
        assertThat(during).isEqualTo("PAID:30000:6000:6000:0");
        assertThat(refused).hasMessageContaining("다시 계산하는 중").hasMessageContaining("환불하지 않았습니다");
        assertThat(untouched).isEqualTo(during);
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
        assertThat(refunded(bill.paymentId())).isEqualTo(4_000);
    }

    @Test
    @DisplayName("바뀐 진료비로 다시 계산하지 못한 수납도 환불을 막고 까닭을 알린다")
    void refundIsBlockedWhileRecalculationKeepsFailing() {
        // given
        Bill bill = bill(30_000);
        complete(bill.paymentId(), 6_000, 6_000);
        withoutBackgroundWorkers(() -> changeFee(bill.feeId(), 10_000));
        jdbc.update("UPDATE payment_recalculation_issue SET reason = 'PROCESSING_FAILED', failure_count = 1 WHERE payment_id = ?", bill.paymentId());

        // when
        Throwable refused = catchThrowable(() -> refund(bill.paymentId(), 1_000, "refund-wait-0002"));

        // then
        assertThat(refused).hasMessageContaining("다시 계산하지 못해 환불하지 않았습니다");
        assertThat(refunded(bill.paymentId())).isZero();
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:30000:6000:6000:0");
    }

    @Test
    @DisplayName("진료비가 바뀌지 않은 완납은 예전처럼 바로 환불된다")
    void refundWithoutRecalculationStillWorks() {
        // given
        Bill bill = bill(30_000);
        complete(bill.paymentId(), 6_000, 6_000);

        // when
        refund(bill.paymentId(), 6_000, "refund-wait-0003");

        // then
        assertThat(payment(bill.paymentId())).isEqualTo("REFUNDED:30000:6000:0:6000");
    }

    private Bill oldBill(String kind) {
        Bill bill = bill(10_000);
        makeOld(bill, kind);
        return bill;
    }

    private void makeOld(Bill bill, String kind) {
        jdbc.update("UPDATE medical_fee SET coverage_kind = ? WHERE medical_fee_id = ?", kind, bill.feeId());
        if (jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'payment' AND column_name = 'coverage_applied'", Long.class) > 0) {
            jdbc.update("UPDATE payment SET coverage_applied = b'0' WHERE payment_id = ?", bill.paymentId());
        }
    }

    private void refund(Long paymentId, long amount, String key) {
        paymentService.refundPayment(paymentId, new PaymentRefundRequest(amount, PaymentMethod.CASH), key);
    }

    private static PaymentUpdateRequest partial(long amount, long confirmed) {
        PaymentUpdateRequest request = new PaymentUpdateRequest();
        request.setPaymentAmount(amount);
        request.setPaymentMethod(PaymentMethod.CASH);
        request.setConfirmedSelfPay(confirmed);
        request.setConfirmedRemainMoney(confirmed);
        return request;
    }

    private Long insurance(Long paymentId) {
        return jdbc.queryForObject("SELECT payment_insurance_money FROM payment WHERE payment_id = ?", Long.class, paymentId);
    }

    private Long refunded(Long paymentId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM payment_transaction WHERE payment_id = ? AND transaction_type = 'REFUND'", Long.class, paymentId);
    }

    private List<String> kinds(Long treatmentId) {
        return jdbc.queryForList("SELECT coverage_kind FROM medical_fee WHERE treatment_id = ? ORDER BY medical_fee_id", String.class, treatmentId);
    }

    private List<String> reasons(Long treatmentId) {
        return jdbc.queryForList("SELECT CONCAT(reason, ':', status) FROM payment_recalculation_issue WHERE treatment_id = ?", String.class, treatmentId);
    }
}
