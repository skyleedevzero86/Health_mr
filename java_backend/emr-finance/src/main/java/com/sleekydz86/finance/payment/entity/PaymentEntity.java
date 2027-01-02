package com.sleekydz86.finance.payment.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import java.time.LocalDateTime;

@Entity(name = "Payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "treatment_id", referencedColumnName = "treatment_id", nullable = false, unique = true)
    @NotNull(message = "진료 정보는 필수입니다.")
    private TreatmentEntity treatmentEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_no", referencedColumnName = "patient_no")
    private PatientEntity patientEntity;

    @Column(name = "payment_status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    @NotNull
    private PaymentStatus paymentStatus;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_total_amount"))
    private Money paymentTotalAmount;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_self_pay"))
    private Money paymentSelfPay;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_insurance_money"))
    private Money paymentInsuranceMoney;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_current_money"))
    private Money paymentCurrentMoney;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_amount"))
    private Money paymentAmount;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "payment_remain_money"))
    private Money paymentRemainMoney;

    @Column(name = "payment_method", length = 20)
    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    @Column(name = "payment_date", nullable = false)
    private LocalDateTime paymentDate;

    @Column(name = "cancel_reason", columnDefinition = "TEXT")
    private String cancelReason;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "refund_amount"))
    private Money refundAmount;

    @Column(name = "refund_date")
    private LocalDateTime refundDate;

    @Column(name = "refund_method", length = 20)
    @Enumerated(EnumType.STRING)
    private PaymentMethod refundMethod;

    @Column(name = "approval_number", length = 50)
    private String approvalNumber;

    @Column(name = "approval_date")
    private LocalDateTime approvalDate;

    @Column(name = "card_company", length = 50)
    private String cardCompany;

    @Column(name = "received_checked", nullable = false)
    private boolean receivedChecked;

    @Column(name = "self_pay_rate")
    private Double selfPayRate;

    @Column(name = "contract_discount_rate")
    private Long contractDiscountRate;

    @Column(name = "completion_notified_at")
    private LocalDateTime completionNotifiedAt;

    @Column(name = "coverage_applied", nullable = false)
    @ColumnDefault("false")
    private boolean coverageApplied;

    @Builder
    private PaymentEntity(
            Long paymentId,
            TreatmentEntity treatmentEntity,
            PatientEntity patientEntity,
            PaymentStatus paymentStatus,
            Money paymentTotalAmount,
            Money paymentSelfPay,
            Money paymentInsuranceMoney,
            Money paymentCurrentMoney,
            Money paymentAmount,
            Money paymentRemainMoney,
            PaymentMethod paymentMethod,
            LocalDateTime paymentDate,
            String cancelReason,
            Money refundAmount,
            LocalDateTime refundDate,
            PaymentMethod refundMethod,
            String approvalNumber,
            LocalDateTime approvalDate,
            String cardCompany
    ) {
        this.paymentId = paymentId;
        this.treatmentEntity = treatmentEntity;
        this.patientEntity = patientEntity;
        this.paymentStatus = paymentStatus != null ? paymentStatus : PaymentStatus.UNPAID;
        this.paymentTotalAmount = paymentTotalAmount;
        this.paymentSelfPay = paymentSelfPay;
        this.paymentInsuranceMoney = paymentInsuranceMoney;
        this.paymentCurrentMoney = paymentCurrentMoney != null ? paymentCurrentMoney : Money.zero();
        this.paymentAmount = paymentAmount;
        this.paymentRemainMoney = paymentRemainMoney;
        this.paymentMethod = paymentMethod;
        this.paymentDate = paymentDate;
        this.cancelReason = cancelReason;
        this.refundAmount = refundAmount;
        this.refundDate = refundDate;
        this.refundMethod = refundMethod;
        this.approvalNumber = approvalNumber;
        this.approvalDate = approvalDate;
        this.cardCompany = cardCompany;
    }

    public void initialize(Money totalAmount, Money selfPay, Money insuranceMoney, Money discountAmount) {
        if (totalAmount == null || selfPay == null || insuranceMoney == null || discountAmount == null) {
            throw new IllegalArgumentException("금액 정보는 모두 필수입니다.");
        }
        if (!totalAmount.equals(selfPay.add(insuranceMoney).add(discountAmount))) {
            throw new IllegalArgumentException("총 금액은 본인 부담금과 보험 지원금과 할인액의 합과 일치해야 합니다.");
        }

        this.paymentTotalAmount = totalAmount;
        this.paymentSelfPay = selfPay;
        this.paymentInsuranceMoney = insuranceMoney;
        Money received = this.paymentCurrentMoney != null ? this.paymentCurrentMoney : Money.zero();
        this.paymentCurrentMoney = received;
        this.receivedChecked = true;
        this.coverageApplied = true;
        boolean alreadySettled = this.paymentStatus == PaymentStatus.PAID;
        if ((alreadySettled || !received.isZero()) && received.isGreaterThanOrEqual(selfPay)) {
            this.paymentRemainMoney = Money.zero();
            this.paymentStatus = PaymentStatus.PAID;
            return;
        }
        this.paymentRemainMoney = selfPay.subtract(received);
        this.paymentStatus = received.isZero() ? PaymentStatus.UNPAID : PaymentStatus.PARTIAL;
    }

    public void markCoverageApplied() {
        this.coverageApplied = true;
    }

    public void waitForCoverage(Money totalAmount) {
        if (!isUnpaid() && !isPartial()) {
            throw new IllegalStateException("수납이 끝난 기록은 급여 구분을 기다리는 상태로 바꿀 수 없습니다.");
        }
        this.paymentTotalAmount = totalAmount;
        this.paymentSelfPay = null;
        this.paymentInsuranceMoney = null;
        this.paymentRemainMoney = null;
        this.coverageApplied = true;
    }

    public void complete(PaymentMethod method, String approvalNumber, String cardCompany) {
        validateCanComplete();

        this.paymentStatus = PaymentStatus.PAID;
        this.paymentMethod = method;
        this.paymentDate = LocalDateTime.now();
        this.approvalNumber = approvalNumber;
        this.approvalDate = LocalDateTime.now();
        this.cardCompany = cardCompany;
        this.paymentCurrentMoney = this.paymentSelfPay;
        this.paymentRemainMoney = Money.zero();
        this.receivedChecked = true;
    }

    public void updatePaymentMethod(PaymentMethod method) {
        if (method == null) {
            throw new IllegalArgumentException("결제 수단은 필수입니다.");
        }
        this.paymentMethod = method;
    }

    public void partialPay(Money amount) {
        if (amount == null || amount.isZero()) {
            throw new IllegalArgumentException("결제 금액은 0보다 커야 합니다.");
        }
        if (this.paymentStatus == PaymentStatus.CANCELLED || this.paymentStatus == PaymentStatus.REFUNDED) {
            throw new IllegalStateException("취소되거나 환불된 결제는 부분 결제할 수 없습니다.");
        }
        if (this.paymentRemainMoney == null || amount.isGreaterThanOrEqual(this.paymentRemainMoney)) {
            throw new IllegalArgumentException("결제 금액이 남은 금액보다 크거나 같습니다.");
        }

        this.receivedChecked = true;
        this.paymentCurrentMoney = this.paymentCurrentMoney.add(amount);
        this.paymentRemainMoney = this.paymentRemainMoney.subtract(amount);
        this.paymentDate = LocalDateTime.now();

        if (this.paymentRemainMoney.isZero()) {
            this.paymentStatus = PaymentStatus.PAID;
        } else {
            this.paymentStatus = PaymentStatus.PARTIAL;
        }
    }

    public void cancel(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("취소 사유는 필수입니다.");
        }
        if (this.paymentStatus == PaymentStatus.REFUNDED) {
            throw new IllegalStateException("이미 환불된 결제는 취소할 수 없습니다.");
        }

        this.paymentStatus = PaymentStatus.CANCELLED;
        this.cancelReason = reason;
    }

    public void refund(Money amount, PaymentMethod method) {
        if (amount == null || amount.isZero()) {
            throw new IllegalArgumentException("환불 금액은 0보다 커야 합니다.");
        }
        long refundable = getRefundableAmount();
        if (refundable <= 0) {
            throw new IllegalStateException("환불할 수 있는 금액이 없거나 받은 금액 확인이 필요한 수납입니다.");
        }
        if (amount.getValue() > refundable) {
            throw new IllegalArgumentException("환불 가능한 금액을 넘었습니다.");
        }
        boolean excessRefund = getRefundDueAmount() > 0;
        this.refundAmount = this.refundAmount != null ? this.refundAmount.add(amount) : amount;
        this.refundMethod = method;
        this.refundDate = LocalDateTime.now();
        this.paymentCurrentMoney = this.paymentCurrentMoney.subtract(amount);
        if (!excessRefund) {
            this.paymentStatus = PaymentStatus.REFUNDED;
            this.paymentRemainMoney = this.paymentRemainMoney != null ? this.paymentRemainMoney.add(amount) : null;
        }
    }

    public long getRefundableAmount() {
        Long current = getPaymentCurrentMoneyValue();
        if (current == null || isAmountCheckRequired()) {
            return 0L;
        }
        if (this.paymentStatus == PaymentStatus.REFUNDED) {
            return this.receivedChecked ? current : 0L;
        }
        if (this.paymentStatus != PaymentStatus.PAID && this.paymentStatus != PaymentStatus.PARTIAL) {
            return 0L;
        }
        long excess = getRefundDueAmount();
        return excess > 0 ? excess : current;
    }

    public void recordCalculationBasis(double selfPayRate, long contractDiscountRate) {
        if (hasCalculationBasis()) {
            throw new IllegalStateException("결제 당시 계산 기준은 바꿀 수 없습니다.");
        }
        this.selfPayRate = selfPayRate;
        this.contractDiscountRate = contractDiscountRate;
    }

    public boolean hasCalculationBasis() {
        return this.selfPayRate != null && this.contractDiscountRate != null;
    }

    public boolean markCompletionNotified() {
        if (this.completionNotifiedAt != null) {
            return false;
        }
        this.completionNotifiedAt = LocalDateTime.now();
        return true;
    }

    public boolean isAmountCheckRequired() {
        Long total = getPaymentTotalAmountValue();
        Long selfPay = getPaymentSelfPayValue();
        Long current = getPaymentCurrentMoneyValue();
        return !this.receivedChecked
                && this.paymentStatus != PaymentStatus.REFUNDED
                && total != null && selfPay != null && current != null
                && selfPay < total && current.longValue() == total.longValue();
    }

    public boolean isRefundCheckRequired() {
        Long total = getPaymentTotalAmountValue();
        Long selfPay = getPaymentSelfPayValue();
        Long current = getPaymentCurrentMoneyValue();
        Long refunded = getRefundAmountValue();
        return !this.receivedChecked
                && this.paymentStatus == PaymentStatus.REFUNDED
                && total != null && selfPay != null && current != null && refunded != null
                && selfPay < total && current + refunded == total;
    }

    public long getRefundDueAmount() {
        Long selfPay = getPaymentSelfPayValue();
        Long current = getPaymentCurrentMoneyValue();
        if (this.paymentStatus != PaymentStatus.PAID || selfPay == null || current == null || isAmountCheckRequired()) {
            return 0L;
        }
        return Math.max(current - selfPay, 0L);
    }

    private void validateCanComplete() {
        if (this.paymentStatus == PaymentStatus.PAID) {
            throw new IllegalStateException("이미 결제 완료된 상태입니다.");
        }
        if (this.paymentStatus == PaymentStatus.CANCELLED) {
            throw new IllegalStateException("취소된 결제는 완료할 수 없습니다.");
        }
        if (this.paymentStatus == PaymentStatus.REFUNDED) {
            throw new IllegalStateException("환불된 결제는 완료할 수 없습니다.");
        }
    }

    public boolean isPaid() {
        return this.paymentStatus == PaymentStatus.PAID;
    }


    public boolean isPartial() {
        return this.paymentStatus == PaymentStatus.PARTIAL;
    }


    public boolean isUnpaid() {
        return this.paymentStatus == PaymentStatus.UNPAID;
    }

    public boolean isRefunded() {
        return this.paymentStatus == PaymentStatus.REFUNDED;
    }

    public boolean isAmountUndecided() {
        return (isUnpaid() || isPartial())
                && (getPaymentSelfPayValue() == null || getPaymentRemainMoneyValue() == null);
    }

    public Long getPaymentTotalAmountValue() {
        return paymentTotalAmount != null ? paymentTotalAmount.getValue() : null;
    }

    public Long getPaymentSelfPayValue() {
        return paymentSelfPay != null ? paymentSelfPay.getValue() : null;
    }

    public Long getPaymentInsuranceMoneyValue() {
        return paymentInsuranceMoney != null ? paymentInsuranceMoney.getValue() : null;
    }

    public Long getPaymentCurrentMoneyValue() {
        return paymentCurrentMoney != null ? paymentCurrentMoney.getValue() : null;
    }

    public Long getPaymentAmountValue() {
        return paymentAmount != null ? paymentAmount.getValue() : null;
    }

    public Long getPaymentRemainMoneyValue() {
        return paymentRemainMoney != null ? paymentRemainMoney.getValue() : null;
    }

    public Long getRefundAmountValue() {
        return refundAmount != null ? refundAmount.getValue() : null;
    }
}