package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentCalculationResult;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.exception.PaymentCoverageUnknownException;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.type.PaymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentRecalculationService {

    private final PaymentRepository paymentRepository;
    private final PaymentCalculationService paymentCalculationService;
    private final PaymentService paymentService;
    private final PaymentRecalculationIssueService issueService;
    private final EntityManager entityManager;

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<String> recalculate(Long treatmentId) {
        PaymentEntity payment = paymentRepository.findByTreatmentEntity_TreatmentId(treatmentId).orElse(null);
        if (payment == null) {
            return Optional.empty();
        }
        if (!isOpenToRecalculation(payment)) {
            paymentRepository.lockTreatment(treatmentId);
            issueService.resolve(payment.getPaymentId());
            return Optional.empty();
        }
        if (payment.getInttCd() == null || payment.getInttCd().equals(TenantContext.getTenantId())) {
            return apply(payment, treatmentId);
        }
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(payment.getInttCd()));
        TenantContext.setTenantId(payment.getInttCd());
        try {
            return apply(payment, treatmentId);
        } finally {
            TenantContext.clear();
        }
    }

    private Optional<String> apply(PaymentEntity payment, Long treatmentId) {
        boolean undecided = !payment.hasCalculationBasis() && canStillDecideBasis(payment);
        PaymentCalculationService.RateLookup lookup = undecided
                ? paymentCalculationService.tryVerifiedRates(payment.getPatientEntity())
                : PaymentCalculationService.RateLookup.UNCONFIRMED;
        Optional<PaymentCalculationService.Rates> late = lookup.rates();

        paymentRepository.lockTreatment(treatmentId);
        entityManager.refresh(payment, LockModeType.PESSIMISTIC_WRITE);
        if (!isOpenToRecalculation(payment)) {
            issueService.resolve(payment.getPaymentId());
            return Optional.empty();
        }
        if (undecided && late.isEmpty() && !payment.hasCalculationBasis()) {
            issueService.record(payment, RecalculationIssueReason.QUALIFICATION_FAILED);
            return lookup.typeProblem();
        }
        if (payment.isAmountCheckRequired()) {
            issueService.record(payment, RecalculationIssueReason.AMOUNT_CHECK_REQUIRED);
            return Optional.empty();
        }
        if (late.isPresent() && canStillDecideBasis(payment)) {
            payment.recordCalculationBasis(late.get().selfPayRate(), late.get().discountRate());
        }
        if (!payment.hasCalculationBasis()) {
            issueService.record(payment, RecalculationIssueReason.BASIS_UNKNOWN);
            return paymentCalculationService.currentFees(treatmentId).isOnlyCovered()
                    ? Optional.empty() : Optional.of(PaymentCoverageUnknownException.WITHOUT_RATE);
        }

        FeeBreakdown fees = paymentCalculationService.currentFees(treatmentId);
        PaymentCalculationService.Rates rates =
                new PaymentCalculationService.Rates(payment.getSelfPayRate(), payment.getContractDiscountRate());
        PaymentStatus previousStatus = payment.getPaymentStatus();
        if (!fees.isDecidedFor(rates) || isPaidBeforeCoverageRule(payment, fees, rates)) {
            return leaveForCoverageCheck(payment, fees);
        }

        PaymentCalculationResult result = paymentCalculationService.calculate(fees, rates);
        payment.initialize(Money.of(result.getTotalAmount()), Money.of(result.getSelfPay()),
                Money.of(result.getInsuranceMoney()), Money.of(result.getDiscountAmount()));
        paymentRepository.save(payment);

        boolean completed = false;
        if (previousStatus == PaymentStatus.PAID) {
            payment.markCompletionNotified();
        } else if (payment.getPaymentStatus() == PaymentStatus.PAID && result.getSelfPay() > 0) {
            completed = payment.markCompletionNotified();
        }
        issueService.resolve(payment.getPaymentId());
        paymentService.afterRecalculation(payment, completed);
        log.info("결제 금액 재계산 완료: PaymentId={}, TreatmentId={}", payment.getPaymentId(), treatmentId);
        return Optional.empty();
    }

    private Optional<String> leaveForCoverageCheck(PaymentEntity payment, FeeBreakdown fees) {
        if (payment.getPaymentStatus() != PaymentStatus.PAID) {
            payment.waitForCoverage(Money.of(fees.total()));
            paymentRepository.save(payment);
        }
        issueService.record(payment, RecalculationIssueReason.COVERAGE_UNKNOWN);
        paymentService.afterRecalculation(payment, false);
        log.warn("급여 구분을 확인해야 해 수납 금액을 다시 계산하지 않았습니다: PaymentId={}", payment.getPaymentId());
        return Optional.of(PaymentCoverageUnknownException.MESSAGE);
    }

    private static boolean isPaidBeforeCoverageRule(PaymentEntity payment, FeeBreakdown fees, PaymentCalculationService.Rates rates) {
        return payment.getPaymentStatus() == PaymentStatus.PAID && !payment.isCoverageApplied()
                && !rates.paysAll() && !fees.isOnlyCovered();
    }

    private boolean canStillDecideBasis(PaymentEntity payment) {
        return payment.getPaymentStatus() == PaymentStatus.UNPAID
                && payment.getRefundAmountValue() == null
                && (payment.getPaymentCurrentMoneyValue() == null || payment.getPaymentCurrentMoneyValue() == 0L)
                && issueService.isWaitingForQualification(payment.getPaymentId());
    }

    private static boolean isOpenToRecalculation(PaymentEntity payment) {
        PaymentStatus status = payment.getPaymentStatus();
        return status == PaymentStatus.UNPAID || status == PaymentStatus.PARTIAL || status == PaymentStatus.PAID;
    }
}
