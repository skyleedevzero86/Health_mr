package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.payment.dto.CoverageConfirmRequest;
import com.sleekydz86.finance.payment.dto.CoverageConfirmRequest.FeeCoverage;
import com.sleekydz86.finance.payment.dto.CoverageConfirmResponse;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.service.PaymentCoverageService;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class CoverageConfirmMySqlTest extends FeePaymentMySqlTestSupport {

    private static final String REASON = "수가 고시와 처방 기록을 대조함";

    @Autowired
    private PaymentCoverageService coverageService;
    @Autowired
    private FinancePermissionService permissions;

    private CoverageConfirmResponse confirm(Long treatmentId, Map<Long, CoverageKind> kinds) {
        return coverageService.confirm(doctor(), treatmentId, new CoverageConfirmRequest(REASON,
                kinds.entrySet().stream().map(kind -> new FeeCoverage(kind.getKey(), kind.getValue())).toList()));
    }

    private void makeOld(Bill bill, String kind, boolean keepsRate) {
        jdbc.update("UPDATE medical_fee SET coverage_kind = ? WHERE medical_fee_id = ?", kind, bill.feeId());
        jdbc.update("UPDATE payment SET coverage_applied = b'0' WHERE payment_id = ?", bill.paymentId());
        if (!keepsRate) {
            jdbc.update("UPDATE payment SET self_pay_rate = NULL, contract_discount_rate = NULL WHERE payment_id = ?", bill.paymentId());
        }
    }

    private List<String> kinds(Long treatmentId) {
        return jdbc.queryForList("SELECT coverage_kind FROM medical_fee WHERE treatment_id = ? ORDER BY medical_fee_id", String.class, treatmentId);
    }

    private Map<String, Object> audit(String action, Long paymentId) {
        return jdbc.queryForMap("SELECT user_id, before_data, after_data, outcome FROM " + auditTable()
                + " WHERE action_type = ? AND entity_id = ?", action, paymentId.toString());
    }

    private String auditTable() {
        return jdbc.queryForObject("SELECT table_name FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND column_name = 'before_data' ORDER BY table_name LIMIT 1", String.class);
    }

    private long audits(Long paymentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + auditTable() + " WHERE action_type LIKE 'PAYMENT_COVERAGE%' AND entity_id = ?",
                Long.class, paymentId.toString());
    }

    @Test
    @DisplayName("구분이 없어 금액을 정하지 못한 수납은 담당자가 구분을 확인하면 금액이 정해지고 수납되며 앞뒤와 사유가 감사 기록에 남는다")
    void confirmedBillIsCollected() {
        // given
        Long treatmentId = finishedTreatment();
        addFee(treatmentId, 3_000, "COVERED");
        Long covered = addFee(treatmentId, 10_000, null);
        Long nonCovered = addFee(treatmentId, 5_000, null);
        Long paymentId = registerPayment(treatmentId);
        String waiting = payment(paymentId);

        // when
        CoverageConfirmResponse answer = confirm(treatmentId, Map.of(covered, CoverageKind.COVERED, nonCovered, CoverageKind.NON_COVERED));
        complete(paymentId, 7_600, 7_600);

        // then
        assertThat(waiting).isEqualTo("UNPAID:18000:0");
        assertThat(answer.amountDecided()).isTrue();
        assertThat(answer.paymentSelfPay()).isEqualTo(7_600);
        assertThat(kinds(treatmentId)).containsExactly("COVERED", "COVERED", "NON_COVERED");
        assertThat(payment(paymentId)).isEqualTo("PAID:18000:7600:7600:0");
        Map<String, Object> saved = audit("PAYMENT_COVERAGE_CONFIRM", paymentId);
        assertThat(saved).containsEntry("user_id", doctor()).containsEntry("outcome", "SUCCESS");
        assertThat((String) saved.get("before_data")).contains("\"coverageKind\":null", "\"totalAmount\":18000", "\"selfPay\":null");
        assertThat((String) saved.get("after_data")).contains("COVERED", "NON_COVERED", REASON, covered.toString(), nonCovered.toString());
        Map<String, Object> result = audit("PAYMENT_COVERAGE_RESULT", paymentId);
        assertThat((String) result.get("before_data")).contains("\"selfPay\":null");
        assertThat((String) result.get("after_data")).contains("\"selfPay\":7600");
    }

    @Test
    @DisplayName("옛 방식으로 계산한 미수납도 구분을 확인하면 새 규칙으로 계산한 금액으로 수납된다")
    void oldUnpaidBillIsCollectedAfterConfirm() {
        // given
        Bill bill = bill(10_000);
        makeOld(bill, null, true);
        Throwable before = catchThrowable(() -> complete(bill.paymentId(), 2_000, 2_000));

        // when
        CoverageConfirmResponse answer = confirm(bill.treatmentId(), Map.of(bill.feeId(), CoverageKind.FULL_SELF_PAY));
        complete(bill.paymentId(), 10_000, 10_000);

        // then
        assertThat(before).hasMessageContaining("급여 구분이 정해지지 않은 진료비");
        assertThat(answer.amountDecided()).isTrue();
        assertThat(payment(bill.paymentId())).isEqualTo("PAID:10000:10000:10000:0");
    }

    @Test
    @DisplayName("부담률 기록이 없는 옛 미수납은 모두 급여로 확인되면 원래 금액으로 수납되고 비급여가 있으면 구분만 남기고 금액은 추측하지 않는다")
    void billWithoutRateIsNotGuessed() {
        // given
        Bill covered = bill(10_000);
        makeOld(covered, null, false);
        Bill nonCovered = bill(10_000);
        makeOld(nonCovered, null, false);

        // when
        CoverageConfirmResponse decided = confirm(covered.treatmentId(), Map.of(covered.feeId(), CoverageKind.COVERED));
        complete(covered.paymentId(), 2_000, 2_000);
        CoverageConfirmResponse undecided = confirm(nonCovered.treatmentId(), Map.of(nonCovered.feeId(), CoverageKind.NON_COVERED));
        Throwable refused = catchThrowable(() -> complete(nonCovered.paymentId(), 2_000, 2_000));

        // then
        assertThat(decided.amountDecided()).isTrue();
        assertThat(payment(covered.paymentId())).isEqualTo("PAID:10000:2000:2000:0");
        assertThat(undecided.amountDecided()).isFalse();
        assertThat(undecided.message()).contains("본인부담률 기록이 없고");
        assertThat(refused).hasMessageContaining("본인부담률 기록이 없고");
        assertThat(payment(nonCovered.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(audit("PAYMENT_COVERAGE_RESULT", nonCovered.paymentId())).containsEntry("outcome", "FAILURE");
    }

    @Test
    @DisplayName("일부 수납한 건은 확인한 뒤 막혔던 환불이 풀리고 받은 돈은 그대로다")
    void partialBillIsOpenedForRefund() {
        // given
        Bill bill = bill(30_000);
        PaymentUpdateRequest part = new PaymentUpdateRequest();
        part.setPaymentAmount(5_000L);
        part.setPaymentMethod(PaymentMethod.CASH);
        part.setConfirmedSelfPay(6_000L);
        part.setConfirmedRemainMoney(6_000L);
        paymentController.updatePayment(bill.paymentId(), part, doctor());
        Long late = addFee(bill.treatmentId(), 1_000, null);
        until(() -> payment(bill.paymentId()).equals("PARTIAL:31000:5000"));

        // when
        Throwable blocked = catchThrowable(() -> refund(bill.paymentId(), "coverage-refund-1"));
        confirm(bill.treatmentId(), Map.of(late, CoverageKind.NON_COVERED));
        String decided = payment(bill.paymentId());
        refund(bill.paymentId(), "coverage-refund-1");

        // then
        assertThat(blocked).hasMessageContaining("환불하지 않았습니다");
        assertThat(decided).isEqualTo("PARTIAL:31000:7000:5000:2000");
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM payment_transaction WHERE payment_id = ? AND transaction_type = 'REFUND'",
                Long.class, bill.paymentId())).isEqualTo(1_000);
    }

    @Test
    @DisplayName("완납한 수납은 확인으로도 금액과 상태와 진료비 구분이 바뀌지 않는다")
    void completedBillIsNotTouched() {
        // given
        Bill bill = bill(10_000);
        complete(bill.paymentId(), 2_000, 2_000);
        makeOld(bill, null, true);
        String before = payment(bill.paymentId());

        // when
        Throwable refused = catchThrowable(() -> confirm(bill.treatmentId(), Map.of(bill.feeId(), CoverageKind.NON_COVERED)));

        // then
        assertThat(refused).hasMessageContaining("완납했거나");
        assertThat(payment(bill.paymentId())).isEqualTo(before);
        assertThat(kinds(bill.treatmentId())).containsOnlyNulls();
        assertThat(audits(bill.paymentId())).isZero();
    }

    @Test
    @DisplayName("권한이 없거나 진료비를 빠뜨리거나 이미 정해진 구분을 바꾸려 하거나 다른 병원 수납이면 아무것도 바꾸지 않는다")
    void wrongRequestsChangeNothing() {
        // given
        Long treatmentId = finishedTreatment();
        Long decided = addFee(treatmentId, 3_000, "COVERED");
        Long first = addFee(treatmentId, 10_000, null);
        Long second = addFee(treatmentId, 5_000, null);
        Long paymentId = registerPayment(treatmentId);
        String waiting = payment(paymentId);

        // when
        Throwable missing = catchThrowable(() -> confirm(treatmentId, Map.of(first, CoverageKind.COVERED)));
        Throwable overwritten = catchThrowable(() -> confirm(treatmentId,
                Map.of(decided, CoverageKind.NON_COVERED, first, CoverageKind.COVERED, second, CoverageKind.COVERED)));
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));
        Throwable denied = catchThrowable(() -> confirm(treatmentId, Map.of(first, CoverageKind.COVERED, second, CoverageKind.COVERED)));
        org.mockito.Mockito.reset(permissions);
        jdbc.update("UPDATE payment SET intt_cd = 'OTHER' WHERE payment_id = ?", paymentId);
        Throwable elsewhere = catchThrowable(() -> confirm(treatmentId, Map.of(first, CoverageKind.COVERED, second, CoverageKind.COVERED)));

        // then
        assertThat(missing).hasMessageContaining("화면에서 본 것과 다릅니다");
        assertThat(overwritten).hasMessageContaining("화면에서 본 것과 다릅니다");
        assertThat(denied).isInstanceOf(ForbiddenException.class).hasMessageContaining("수납 정책 관리 권한");
        assertThat(elsewhere).hasMessageContaining("찾을 수 없습니다");
        assertThat(kinds(treatmentId)).containsExactly("COVERED", null, null);
        assertThat(payment(paymentId)).isEqualTo(waiting);
        assertThat(audits(paymentId)).isZero();
    }

    @Test
    @DisplayName("두 담당자가 동시에 다르게 확인하면 한 사람의 구분만 저장되고 다른 사람은 이미 확인했다는 안내를 받는다")
    void onlyOneConfirmWins() throws Exception {
        // given
        Long treatmentId = finishedTreatment();
        Long fee = addFee(treatmentId, 10_000, null);
        Long paymentId = registerPayment(treatmentId);
        CyclicBarrier together = new CyclicBarrier(2);
        ExecutorService people = Executors.newFixedThreadPool(2);
        String institution = com.sleekydz86.core.tenant.TenantContext.requireTenantId();

        // when
        List<Object> answers = new ArrayList<>();
        try {
            List<Future<Object>> running = new ArrayList<>();
            for (CoverageKind kind : List.of(CoverageKind.COVERED, CoverageKind.NON_COVERED)) {
                running.add(people.submit((Callable<Object>) () -> {
                    com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of(institution));
                    com.sleekydz86.core.tenant.TenantContext.setTenantId(institution);
                    try {
                        together.await();
                        return confirm(treatmentId, Map.of(fee, kind));
                    } catch (RuntimeException e) {
                        return e;
                    } finally {
                        com.sleekydz86.core.tenant.TenantContext.clear();
                    }
                }));
            }
            for (Future<Object> one : running) {
                answers.add(one.get());
            }
        } finally {
            people.shutdownNow();
        }

        // then
        assertThat(answers).filteredOn(CoverageConfirmResponse.class::isInstance).hasSize(1);
        assertThat(answers).filteredOn(RuntimeException.class::isInstance).singleElement()
                .satisfies(e -> assertThat((RuntimeException) e).hasMessageContaining("확인할 진료비가 없습니다"));
        String selfPay = kinds(treatmentId).equals(List.of("COVERED")) ? "2000" : "10000";
        assertThat(payment(paymentId)).isEqualTo("UNPAID:10000:" + selfPay + ":0:" + selfPay);
        assertThat(audits(paymentId)).isEqualTo(2);
    }

    @Test
    @DisplayName("자격 조회가 실패한 동안 만든 구분 없는 수납은 자격이 확인된 뒤에도 급여로 보지 않고 구분을 확인해야 수납된다")
    void qualificationFailureDoesNotHideUnknownCoverage() {
        // given
        Long treatmentId = finishedTreatment();
        Long fee = addFee(treatmentId, 10_000, null);
        when(qualificationService.getVerifiedQualifications(anyLong())).thenReturn(Mono.error(new IllegalStateException("자격 서버 응답 없음")));
        Long paymentId = registerPayment(treatmentId);
        Throwable whileDown = catchThrowable(() -> complete(paymentId, 10_000, 10_000));

        // when
        when(qualificationService.getVerifiedQualifications(anyLong())).thenReturn(Mono.just(insured()));
        Throwable afterBack = catchThrowable(() -> complete(paymentId, 2_000, 2_000));
        CoverageConfirmResponse answer = confirm(treatmentId, Map.of(fee, CoverageKind.COVERED));
        complete(paymentId, 2_000, 2_000);

        // then
        assertThat(whileDown).isNotNull();
        assertThat(afterBack).isNotNull();
        assertThat(answer.amountDecided()).isTrue();
        assertThat(payment(paymentId)).isEqualTo("PAID:10000:2000:2000:0");
    }

    @Test
    @DisplayName("항목을 바꿔 급여 구분이 달라지면 권한과 사유가 있어야 하고 앞뒤 금액과 구분과 담당자와 사유가 감사 기록에 남는다")
    void itemChangeThatChangesCoverageNeedsPermissionAndReason() {
        // given
        Bill bill = bill(10_000);
        Long nonCovered = type(12_000, "NON_COVERED");
        MedicalFeeUpdateRequest withReason = new MedicalFeeUpdateRequest(nonCovered, null, null, " 비급여 처치로 바로잡음 ");

        // when
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));
        Throwable denied = change(bill.feeId(), withReason);
        Throwable nobody = catchThrowable(() -> medicalFeeService.updateMedicalFee(bill.feeId(), withReason));
        org.mockito.Mockito.reset(permissions);
        Throwable noReason = change(bill.feeId(), new MedicalFeeUpdateRequest(nonCovered, null, null, " "));
        String untouched = payment(bill.paymentId());
        List<String> kindBefore = kinds(bill.treatmentId());
        Throwable allowed = change(bill.feeId(), withReason);

        // then
        assertThat(denied).isInstanceOf(ForbiddenException.class).hasMessageContaining("수납 정책 관리 권한");
        assertThat(nobody).isInstanceOf(ForbiddenException.class);
        assertThat(noReason).hasMessageContaining("변경 사유를 적어 주세요");
        assertThat(untouched).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(kindBefore).containsExactly("COVERED");
        assertThat(allowed).isNull();
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:12000:12000:0:12000");
        Map<String, Object> change = audit("MEDICAL_FEE_COVERAGE_CHANGE", bill.feeId());
        assertThat(change).containsEntry("user_id", doctor()).containsEntry("outcome", "SUCCESS");
        assertThat((String) change.get("before_data")).contains("\"coverageKind\":\"COVERED\"", "\"totalAmount\":10000").doesNotContain("reason");
        assertThat((String) change.get("after_data")).contains("\"coverageKind\":\"NON_COVERED\"", "\"totalAmount\":12000", "\"reason\":\"비급여 처치로 바로잡음\"");
        Map<String, Object> result = audit("PAYMENT_COVERAGE_RESULT", bill.paymentId());
        assertThat((String) result.get("before_data")).contains("\"selfPay\":2000");
        assertThat((String) result.get("after_data")).contains("\"selfPay\":12000");
    }

    @Test
    @DisplayName("단가를 직접 바꾸면 구분이 같아도 권한과 사유가 있어야 하고 수동 변경으로 기록된다")
    void handMadePriceNeedsPermissionAndReason() {
        // given
        Bill bill = bill(10_000);
        Long sameKind = type(20_000, "COVERED");
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));

        // when
        Throwable denied = change(bill.feeId(), new MedicalFeeUpdateRequest(null, null, 1_000L, "할인"));
        Throwable withItem = change(bill.feeId(), new MedicalFeeUpdateRequest(sameKind, null, 1_000L, "할인"));
        Throwable samePrice = change(bill.feeId(), new MedicalFeeUpdateRequest(null, null, 10_000L));
        org.mockito.Mockito.reset(permissions);
        Throwable noReason = change(bill.feeId(), new MedicalFeeUpdateRequest(null, null, 1_000L));
        String untouched = payment(bill.paymentId());
        Throwable allowed = change(bill.feeId(), new MedicalFeeUpdateRequest(null, null, 15_000L, "야간 가산을 더함"));

        // then
        assertThat(denied).isInstanceOf(ForbiddenException.class).hasMessageContaining("단가를 직접 바꿀");
        assertThat(withItem).isInstanceOf(ForbiddenException.class);
        assertThat(samePrice).isNull();
        assertThat(noReason).hasMessageContaining("변경 사유를 적어 주세요");
        assertThat(untouched).isEqualTo("UNPAID:10000:2000:0:2000");
        assertThat(allowed).isNull();
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:15000:3000:0:3000");
        Map<String, Object> change = audit("MEDICAL_FEE_PRICE_CHANGE", bill.feeId());
        assertThat(change).containsEntry("user_id", doctor());
        assertThat((String) change.get("before_data")).contains("\"medicalFeeAmount\":10000");
        assertThat((String) change.get("after_data")).contains("\"medicalFeeAmount\":15000", "\"priceSource\":\"MANUAL\"", "야간 가산을 더함");
        assertThat((String) audit("PAYMENT_AMOUNT_RESULT", bill.paymentId()).get("after_data")).contains("\"selfPay\":3000");
    }

    @Test
    @DisplayName("담당자가 직접 정한 단가는 다른 항목으로 바꿨다 되돌리는 길로도 권한 없이 지울 수 없고 기준 단가가 0원인 항목으로도 바꿀 수 없다")
    void handMadePriceCannotBeErasedThroughAnotherItem() {
        // given
        Bill bill = bill(10_000);
        Bill plain = bill(10_000);
        Long sameKind = type(20_000, "COVERED");
        Long free = type(5_000, "COVERED");
        jdbc.update("UPDATE medical_type SET medical_type_fee = 0 WHERE medical_type_id = ?", free);
        changeFee(bill.feeId(), 15_000);
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));

        // when
        Throwable erased = change(bill.feeId(), new MedicalFeeUpdateRequest(sameKind, null, null));
        Throwable toZero = change(plain.feeId(), new MedicalFeeUpdateRequest(free, null, null));
        Throwable ordinary = change(plain.feeId(), new MedicalFeeUpdateRequest(sameKind, null, null));
        jdbc.update("UPDATE medical_type SET medical_type_fee = 0 WHERE medical_type_id = (SELECT medical_type_id FROM medical_fee WHERE medical_fee_id = ?)", bill.feeId());
        Throwable fromZero = change(bill.feeId(), new MedicalFeeUpdateRequest(sameKind, null, null));

        // then
        assertThat(erased).isInstanceOf(ForbiddenException.class);
        assertThat(toZero).hasMessageContaining("기준 수가가 정해지지 않은 항목");
        assertThat(fromZero).isInstanceOf(ForbiddenException.class);
        assertThat(ordinary).isNull();
        assertThat(price(bill.feeId())).isEqualTo(15_000);
        assertThat(price(plain.feeId())).isEqualTo(20_000);
    }

    @Test
    @DisplayName("감사 기록을 남기지 못하면 단가 변경과 삭제도 함께 되돌려진다")
    void auditFailureRollsBackPriceChange() {
        // given
        Bill bill = bill(10_000);
        String table = auditTable();
        Throwable changed;
        Throwable deleted;

        // when
        jdbc.execute("RENAME TABLE " + table + " TO audit_log_away");
        try {
            changed = change(bill.feeId(), new MedicalFeeUpdateRequest(null, null, 15_000L, "야간 가산을 더함"));
            deleted = catchThrowable(() -> removeFee(bill.feeId()));
        } finally {
            jdbc.execute("RENAME TABLE audit_log_away TO " + table);
        }

        // then
        assertThat(changed).isNotNull();
        assertThat(deleted).isNotNull();
        assertThat(price(bill.feeId())).isEqualTo(10_000);
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
    }

    private long price(Long feeId) {
        return jdbc.queryForObject("SELECT medical_fee_amount FROM medical_fee WHERE medical_fee_id = ?", Long.class, feeId);
    }

    @Test
    @DisplayName("진료비를 지우고 다른 항목으로 다시 넣는 길도 권한과 사유 없이는 막히고 지운 내용과 사유가 남는다")
    void deletingToRegisterAgainNeedsPermissionAndReason() {
        // given
        Bill bill = bill(10_000);
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));

        // when
        Throwable denied = catchThrowable(() -> removeFee(bill.feeId()));
        org.mockito.Mockito.reset(permissions);
        Throwable noReason = catchThrowable(() -> asStaff(doctor(), () -> medicalFeeService.deleteMedicalFee(bill.feeId(), " ")));
        List<String> kept = kinds(bill.treatmentId());
        removeFee(bill.feeId());

        // then
        assertThat(denied).isInstanceOf(ForbiddenException.class).hasMessageContaining("진료비를 삭제할");
        assertThat(noReason).hasMessageContaining("사유가 필요합니다");
        assertThat(kept).containsExactly("COVERED");
        assertThat(kinds(bill.treatmentId())).isEmpty();
        Map<String, Object> deleted = audit("MEDICAL_FEE_DELETE", bill.feeId());
        assertThat(deleted).containsEntry("user_id", doctor());
        assertThat((String) deleted.get("before_data")).contains("\"coverageKind\":\"COVERED\"", "\"medicalFeeAmount\":10000");
        assertThat((String) deleted.get("after_data")).contains("잘못 등록함");
    }

    @Test
    @DisplayName("구분이 같은 항목으로 바꿔 수가 기준 단가가 들어가거나 수량만 바꾸면 예전처럼 권한과 사유를 묻지 않는다")
    void itemChangeWithSameCoverageStaysAsBefore() {
        // given
        Bill bill = bill(10_000);
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));

        // when
        Throwable item = change(bill.feeId(), new MedicalFeeUpdateRequest(type(20_000, "COVERED"), null, null));
        Throwable quantity = change(bill.feeId(), new MedicalFeeUpdateRequest(null, 2, null));
        until(() -> payment(bill.paymentId()).equals("UNPAID:40000:8000:0:8000"));

        // then
        assertThat(item).isNull();
        assertThat(quantity).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + auditTable() + " WHERE action_type LIKE 'MEDICAL_FEE%CHANGE' AND entity_id = ?",
                Long.class, bill.feeId().toString())).isZero();
    }

    @Test
    @DisplayName("수가 기준의 구분이 바뀐 뒤 같은 항목을 다시 보내 진료비의 구분을 바꾸는 길도 권한을 묻는다")
    void sameItemCannotBringNewCoverageWithoutPermission() {
        // given
        Bill bill = bill(10_000);
        Long sameType = jdbc.queryForObject("SELECT medical_type_id FROM medical_fee WHERE medical_fee_id = ?", Long.class, bill.feeId());
        jdbc.update("UPDATE medical_type SET coverage_kind = 'NON_COVERED' WHERE medical_type_id = ?", sameType);
        doThrow(new ForbiddenException("이 작업을 할 권한이 없습니다.")).when(permissions).require(anyLong(), eq(FinancePermission.POLICY_MANAGE));

        // when
        Throwable denied = change(bill.feeId(), new MedicalFeeUpdateRequest(sameType, null, null, "다시 저장"));

        // then
        assertThat(denied).isInstanceOf(ForbiddenException.class);
        assertThat(kinds(bill.treatmentId())).containsExactly("COVERED");
        assertThat(payment(bill.paymentId())).isEqualTo("UNPAID:10000:2000:0:2000");
    }

    private Throwable change(Long feeId, MedicalFeeUpdateRequest request) {
        return catchThrowable(() -> asStaff(doctor(), () -> coverageService.changeFee(feeId, request)));
    }

    private void refund(Long paymentId, String key) {
        paymentService.refundPayment(paymentId, new PaymentRefundRequest(1_000L, PaymentMethod.CASH), key);
    }
}
